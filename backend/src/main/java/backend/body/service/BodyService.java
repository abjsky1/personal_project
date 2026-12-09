package backend.body.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import backend.body.model.dto.BodyBasis;
import backend.body.model.dto.BodyPage;
import backend.body.model.dto.CompTarget;
import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.MyDayWithTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.dto.TodayLine;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.MemberBody;
import backend.body.model.repository.BodyCompositionRepository;
import backend.body.model.repository.MemberBodyRepository;
import backend.body.model.vo.ActivityLevel;
import backend.body.model.vo.BodyCompRule;
import backend.body.model.vo.Kdri2025;
import backend.member.model.repository.MemberRepository;
import backend.post.model.dto.MyDay;
import backend.post.model.vo.MealDay;
import backend.post.service.PostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 몸 정보 저장, 지우기, 권장량 (JM-116, 기획서 20.3, 20.11)
// 로그에는 값을 남기지 않는다: 회원 번호와 저장인지 지움인지만
@Slf4j
@Service
@RequiredArgsConstructor
public class BodyService {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private final MemberBodyRepository memberBodyRepository;
    private final BodyCompositionRepository bodyCompositionRepository;
    private final MemberRepository memberRepository;
    private final PostService postService;

    // SAVED: 저장함 / NEED_CONSENT: 몸 정보가 없는데(처음 저장) 동의하지 않음 / GONE: 그사이 탈퇴한 회원
    public enum SaveResult {
        SAVED,
        NEED_CONSENT,
        GONE
    }

    @Transactional(readOnly = true)
    public Optional<MemberBody> find(Long memberId){
        return memberBodyRepository.findById(memberId);
    }

    // 몸 화면: 몸 정보와 체성분 측정(최근부터)을 한 트랜잭션에서 읽는다 (JM-118. 따로 읽으면 트랜잭션의 설정 문장과 커밋이 더 붙는다)
    @Transactional(readOnly = true)
    public BodyPage page(Long memberId){
        return new BodyPage(memberBodyRepository.findById(memberId) , bodyCompositionRepository.findByMemberIdOrderByMeasuredAtDesc(memberId));
    }

    // 회원 한 명의 권장량 (저장하지 않고 열 때마다 계산한다, 기획서 20.4). 나이는 오늘(한국 날짜)의 해로 센다
    @Transactional(readOnly = true)
    public MyTarget targetOf(Long memberId){
        return targetOf(read(memberId).basis());
    }

    // 이미 읽은 몸의 값으로 권장량을 계산한다 (DB를 다시 읽지 않는다. 몸 화면은 칸에 채울 몸 정보와 측정 목록을 읽은 김에 쓴다)
    public MyTarget targetOf(BodyBasis basis){
        return Kdri2025.of(basis.values() , MealDay.today());
    }

    // 권장량에 넣을 몸의 값 (JM-118, 기획서 20.3): 체중은 몸 정보의 몸무게와 체성분 측정의 체중 가운데 더 최근의 것
    // 몸 정보의 몸무게는 몸무게를 넣은(바꾼) 때로, 측정의 체중은 검사일시로 견준다 (예전 결과지를 오늘 넣어도 그 뒤에 넣은 몸무게를 덮지 않게)
    // 시각 없이 날짜만 넣은 측정이 몸무게를 넣은 날과 같은 날이면, 더 늦게 넣은 쪽을 쓴다 (그날의 앞뒤를 알 수 없어서.
    // 측정을 넣은 때는 처음 넣은 때로 본다: 뒤에 다른 칸을 고쳐도 바뀌지 않게)
    // 몸 정보에 몸무게가 없으면 측정의 체중을 쓴다. 두 값이 같으면 몸 정보의 것으로 본다 (화면에 따로 적을 것이 없다)
    // 측정의 체중은 계산에만 넣고 몸 정보에 옮겨 적지 않는다 (체성분을 모두 지우면 남는 것이 없게)
    // latestWeight: 체중이 있는 가장 늦은 측정 (없으면 null)
    public static BodyBasis basisOf(Optional<MemberBody> body , BodyComposition latestWeight){
        if(body.isEmpty()){
            return new BodyBasis(null , null , null);
        }
        BodyValues values = body.get().values();
        if(latestWeight == null || latestWeight.getWeightKg() == null){
            return new BodyBasis(values , null , values.weightKg());
        }
        if(values.weightKg() != null){
            if(values.weightKg().compareTo(latestWeight.getWeightKg()) == 0 || !measuredAfter(latestWeight , body.get().weightTime())){
                return new BodyBasis(values , null , values.weightKg());
            }
        }
        return new BodyBasis(values.withWeight(latestWeight.getWeightKg()) , latestWeight , values.weightKg());
    }

    // 측정이 몸무게를 넣은 때보다 뒤인지
    private static boolean measuredAfter(BodyComposition comp , Instant weightTime){
        LocalDateTime entered = LocalDateTime.ofInstant(weightTime , KOREA);
        LocalDateTime measured = comp.getMeasuredAt();
        if(measured.toLocalTime().equals(LocalTime.MIDNIGHT) && measured.toLocalDate().equals(entered.toLocalDate())){
            return comp.getCreatedAt().isAfter(weightTime);
        }
        return measured.isAfter(entered);
    }

    // 체중이 있는 가장 늦은 측정 (목록은 늦은 것부터라 맨 앞의 것)
    public static BodyComposition latestWithWeight(List<BodyComposition> comps){
        for(BodyComposition comp : comps){
            if(comp.getWeightKg() != null){
                return comp;
            }
        }
        return null;
    }

    // 몸 정보와, 권장량에 쓸 최근 측정 둘(체중, 체성분 기준)을 읽은 것
    private record Read(Optional<MemberBody> body , BodyBasis basis , BodyComposition latestForTarget) {
    }

    // 측정은 몸 정보가 있을 때만 읽는다 (몸 정보가 없으면 권장량도 없어서. 그런 회원의 내 기록과 피드에는 문장이 늘지 않는다)
    private Read read(Long memberId){
        Optional<MemberBody> body = memberBodyRepository.findById(memberId);
        if(body.isEmpty()){
            return new Read(body , basisOf(body , null) , null);
        }
        List<BodyComposition> latest = bodyCompositionRepository.findLatestForBody(memberId);
        return new Read(body , basisOf(body , latestWithWeight(latest)) , latestForTarget(latest));
    }

    // 체성분 기준 칼로리에 쓸 측정: 기초대사량이나 제지방량이 있는 가장 최근 측정 (목록은 최근부터라 맨 앞의 것)
    public static BodyComposition latestForTarget(List<BodyComposition> comps){
        for(BodyComposition comp : comps){
            if(comp.getBmrKcal() != null || comp.getFatFreeMassKg() != null){
                return comp;
            }
        }
        return null;
    }

    // 체성분 기준 하루 칼로리 (JM-118). 섭취기준의 권장량이 없으면 내지 않는다. 활동 단계는 몸 정보의 활동 질문의 답으로 고른다
    public static CompTarget compTargetOf(BodyComposition latest , MyTarget target , Optional<MemberBody> body){
        if(target.target() == null || body.isEmpty()){
            return null;
        }
        BodyValues values = body.get().values();
        return BodyCompRule.of(latest , target.target() , ActivityLevel.of(values.workStyle() , values.exerciseBand()));
    }

    // 내 기록 한 날과 권장량을 한 트랜잭션에서 읽는다 (그날의 글, 그 글들의 분석, 몸 정보, 최근 측정 둘)
    // 따로 부르면 읽기 전용 트랜잭션마다 설정 문장 4개와 커밋이 더 붙는다 (로컬에서 내 기록 한 번에 DB 문장 14개, 묶어서 9개)
    // postService.getMyDay의 @Transactional은 새로 열지 않고 이 트랜잭션에 합류한다
    @Transactional(readOnly = true)
    public MyDayWithTarget dayWithTarget(Long memberId , LocalDate day){
        MyDay myDay = postService.getMyDay(memberId , day);
        Read read = read(memberId);
        MyTarget target = targetOf(read.basis());
        return new MyDayWithTarget(myDay , target , compTargetOf(read.latestForTarget() , target , read.body()));
    }

    // 피드 맨 위 한 줄: 먹은 날로 치는 오늘의 합계(내 기록과 같은 계산)와 하루 권장량 kcal (몸 정보가 없거나 19세 미만이면 null)와 그 이름
    // 권장량은 내 기록과 같게 최근 체중으로 계산한다 (몸 정보가 있으면 측정을 한 문장 더 읽는다). 체성분 줄은 피드에 내지 않는다
    @Transactional(readOnly = true)
    public TodayLine todayLine(Long memberId){
        BigDecimal kcal = postService.getMyDay(memberId , MealDay.currentDay()).totalKcal();
        DailyTarget target = targetOf(memberId).target();
        // 반올림은 화면의 fmt:formatNumber와 같이 HALF_EVEN(0.5는 짝수 쪽)이라, 피드 카드와 내 기록에 보이는 숫자와 어긋나지 않는다
        return new TodayLine(kcal.setScale(0 , RoundingMode.HALF_EVEN).intValue() , target == null ? null : target.kcal() ,
                target == null ? null : target.kcalName());
    }

    // 몸 정보를 저장한다. 처음이면 동의한 때를 함께 남긴다
    // 회원 줄을 먼저 잠근다(for update): 같은 회원의 저장 둘이 같이 와도 줄이 하나만 생기고(둘째는 첫째가 끝난 뒤에 고친다),
    // 저장하는 사이 탈퇴했으면 회원 줄이 없어서 저장하지 않는다 (탈퇴가 몸 정보를 지운 뒤에 다시 생기지 않게)
    @Transactional
    public SaveResult save(Long memberId , BodyValues values , boolean consent){
        if(memberRepository.lockForUpdate(memberId).isEmpty()){
            return SaveResult.GONE;
        }
        MemberBody body = memberBodyRepository.findById(memberId).orElse(null);
        boolean first = body == null;
        if(first){
            // 동의는 처음 저장할 때 받는다. 그사이 다른 탭에서 지웠으면 다시 동의해야 한다
            if(!consent){
                return SaveResult.NEED_CONSENT;
            }
            body = new MemberBody(memberId);
        }
        body.change(values);
        memberBodyRepository.save(body);
        log.info("Member body saved: memberId={}, first={}" , memberId , first);
        return SaveResult.SAVED;
    }

    // 몸 정보 지우기 (동의를 거두는 것과 같다). DB에서 바로 지운다 (기획서 20.11). 지운 것이 있었는지 돌려준다
    // 저장처럼 회원 줄을 먼저 잠근다: 다른 탭의 저장과 겹치면 하나가 끝난 뒤에 다른 하나가 돈다
    // (잠그지 않으면 저장이 읽은 몸 정보를 그사이 지워, 저장의 UPDATE가 0줄이 되고 500 오류가 났다)
    @Transactional
    public boolean delete(Long memberId){
        if(memberRepository.lockForUpdate(memberId).isEmpty()){
            return false;
        }
        int deleted = memberBodyRepository.deleteOf(memberId);
        log.info("Member body deleted: memberId={}, deleted={}" , memberId , deleted);
        return deleted > 0;
    }
}
