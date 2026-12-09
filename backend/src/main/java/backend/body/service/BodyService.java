package backend.body.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.MyDayWithTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.dto.TodayLine;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.MemberBody;
import backend.body.model.repository.MemberBodyRepository;
import backend.body.model.vo.Kdri2025;
import backend.member.model.repository.MemberRepository;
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

    private final MemberBodyRepository memberBodyRepository;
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

    // 회원 한 명의 권장량 (저장하지 않고 열 때마다 계산한다, 기획서 20.4). 나이는 오늘(한국 날짜)의 해로 센다
    @Transactional(readOnly = true)
    public MyTarget targetOf(Long memberId){
        return targetOf(memberBodyRepository.findById(memberId));
    }

    // 이미 읽은 몸 정보로 권장량을 계산한다 (DB를 다시 읽지 않는다. 몸 화면은 칸에 채울 몸 정보를 읽은 김에 쓴다)
    public MyTarget targetOf(Optional<MemberBody> body){
        return Kdri2025.of(body.map(MemberBody::values).orElse(null) , MealDay.today());
    }

    // 내 기록 한 날과 권장량을 한 트랜잭션에서 읽는다 (그날의 글, 그 글들의 분석, 몸 정보)
    // 따로 부르면 읽기 전용 트랜잭션마다 설정 문장 4개와 커밋이 더 붙는다 (로컬에서 내 기록 한 번에 DB 문장 14개, 묶어서 9개)
    // postService.getMyDay의 @Transactional은 새로 열지 않고 이 트랜잭션에 합류한다
    @Transactional(readOnly = true)
    public MyDayWithTarget dayWithTarget(Long memberId , LocalDate day){
        return new MyDayWithTarget(postService.getMyDay(memberId , day) , targetOf(memberId));
    }

    // 피드 맨 위 한 줄: 먹은 날로 치는 오늘의 합계(내 기록과 같은 계산)와 하루 권장량 kcal (몸 정보가 없거나 19세 미만이면 null)와 그 이름
    @Transactional(readOnly = true)
    public TodayLine todayLine(Long memberId){
        MyDayWithTarget today = dayWithTarget(memberId , MealDay.currentDay());
        BigDecimal kcal = today.day().totalKcal();
        DailyTarget target = today.target().target();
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
