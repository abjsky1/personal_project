package backend.body.service;

import java.math.BigDecimal;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import backend.body.model.entity.BodyCompValues;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.CompSource;
import backend.body.model.entity.MemberBody;
import backend.body.model.repository.BodyCompositionRepository;
import backend.body.model.repository.MemberBodyRepository;
import backend.body.model.vo.BodyCompCheck;
import backend.member.model.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 체성분 측정 넣기, 고치기, 지우기 (JM-118, 기획서 20.9, 20.10의 7, 9, 20.11, 영양 기준 자료 6.2)
// 로그에는 값을 남기지 않는다: 회원 번호, 줄 번호, 걸린 검사 번호만
@Slf4j
@Service
@RequiredArgsConstructor
public class BodyCompService {

    // 한 회원이 넣을 수 있는 측정 수 (한 주에 한 번씩 9년쯤)
    public static final int MAX_PER_MEMBER = 500;

    private final BodyCompositionRepository bodyCompositionRepository;
    private final MemberBodyRepository memberBodyRepository;
    private final MemberRepository memberRepository;

    // SAVED: 저장함 / LOOK: 맞춰 보기에 걸려 저장하지 않고 다시 보여 준다 ("이대로 저장"을 누르면 저장)
    // NEED_CONSENT: 첫 측정인데 동의하지 않음 / DUPLICATE: 같은 검사일시의 다른 측정이 있다 / TOO_MANY: MAX_PER_MEMBER개를 넘는다
    // NOT_FOUND: 고칠 측정이 없다 (다른 회원의 번호이거나 그사이 지웠다) / GONE: 그사이 탈퇴한 회원
    public enum SaveResult {
        SAVED,
        LOOK,
        NEED_CONSENT,
        DUPLICATE,
        TOO_MANY,
        NOT_FOUND,
        GONE
    }

    // checked: 칸을 채우고 맞춰 본 결과 (GONE, NOT_FOUND면 null. 화면은 이것으로 계산한 값과 노란 칸을 보인다)
    public record Saved(SaveResult result , BodyCompCheck.Result checked) {
    }

    // 고치기 화면: 측정과 몸 정보의 키 (맞춰 보기 4번에 쓴다)
    public record CompView(BodyComposition comp , BigDecimal heightCm) {
    }

    // 이 회원에게 측정이 하나라도 있는지 (없으면 입력 화면에 동의 칸을 보인다)
    @Transactional(readOnly = true)
    public boolean hasAny(Long memberId){
        return bodyCompositionRepository.countByMemberId(memberId) > 0;
    }

    @Transactional(readOnly = true)
    public Optional<CompView> view(Long memberId , Long id){
        return bodyCompositionRepository.findByIdAndMemberId(id , memberId).map(comp -> new CompView(comp , heightOf(memberId)));
    }

    // 측정을 넣거나(id가 null) 고친다
    // 회원 줄을 먼저 잠근다(for update): 같은 회원의 저장 둘이 같이 와도 같은 검사일시가 두 줄 생기지 않고(고유 인덱스도 막는다),
    // 저장하는 사이 탈퇴했으면 회원 줄이 없어서 저장하지 않는다 (몸 정보의 저장과 같다)
    // accept: 맞춰 보기에 걸린 칸을 확인하고 "이대로 저장"을 눌렀는지
    @Transactional
    public Saved save(Long memberId , Long id , BodyCompValues entered , boolean consent , boolean accept){
        if(memberRepository.lockForUpdate(memberId).isEmpty()){
            return new Saved(SaveResult.GONE , null);
        }
        BodyComposition comp = null;
        if(id != null){
            comp = bodyCompositionRepository.findByIdAndMemberId(id , memberId).orElse(null);
            if(comp == null){
                return new Saved(SaveResult.NOT_FOUND , null);
            }
        }
        BodyCompCheck.Result checked = BodyCompCheck.check(entered , heightOf(memberId));
        if(comp == null){
            long count = bodyCompositionRepository.countByMemberId(memberId);
            // 동의는 첫 측정을 넣을 때 받는다. 그사이 다른 탭에서 모두 지웠으면 다시 동의해야 한다
            if(count == 0 && !consent){
                return new Saved(SaveResult.NEED_CONSENT , checked);
            }
            if(count >= MAX_PER_MEMBER){
                return new Saved(SaveResult.TOO_MANY , checked);
            }
        }
        if(bodyCompositionRepository.existsByMemberIdAndMeasuredAtAndIdNot(memberId , entered.measuredAt() , id == null ? 0L : id)){
            return new Saved(SaveResult.DUPLICATE , checked);
        }
        if(!checked.mismatches().isEmpty() && !accept){
            return new Saved(SaveResult.LOOK , checked);
        }
        boolean first = comp == null;
        if(first){
            comp = new BodyComposition(memberId , CompSource.MANUAL);
        }
        comp.change(checked.values() , checked.computed() , checked.flags());
        bodyCompositionRepository.save(comp);
        log.info("Body composition saved: memberId={}, id={}, created={}, flags={}" , memberId , comp.getId() , first , checked.flags());
        return new Saved(SaveResult.SAVED , checked);
    }

    // 측정 한 줄 지우기. DB에서 바로 지운다 (기획서 20.11). 지운 것이 있었는지 돌려준다
    @Transactional
    public boolean delete(Long memberId , Long id){
        if(memberRepository.lockForUpdate(memberId).isEmpty()){
            return false;
        }
        Optional<BodyComposition> comp = bodyCompositionRepository.findByIdAndMemberId(id , memberId);
        comp.ifPresent(bodyCompositionRepository::delete);
        log.info("Body composition deleted: memberId={}, id={}, deleted={}" , memberId , id , comp.isPresent());
        return comp.isPresent();
    }

    // 체성분 모두 지우기 (동의를 거두는 것과 같다). 지운 줄 수
    @Transactional
    public int deleteAll(Long memberId){
        if(memberRepository.lockForUpdate(memberId).isEmpty()){
            return 0;
        }
        int deleted = bodyCompositionRepository.deleteAllOf(memberId);
        log.info("Body compositions deleted: memberId={}, deleted={}" , memberId , deleted);
        return deleted;
    }

    private BigDecimal heightOf(Long memberId){
        return memberBodyRepository.findById(memberId).map(MemberBody::getHeightCm).orElse(null);
    }
}
