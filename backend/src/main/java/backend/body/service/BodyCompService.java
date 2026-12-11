package backend.body.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import backend.body.model.entity.BodyCompValues;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.CompSource;
import backend.body.model.entity.MemberBody;
import backend.body.model.repository.BodyCompositionRepository;
import backend.body.model.repository.MemberBodyRepository;
import backend.body.model.vo.BodyCompCheck;
import backend.body.model.vo.SheetValues;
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
    private final BodySheetService bodySheetService;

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
    // imported: 결과지의 신체변화에서 함께 넣은 지난 측정 수 (JM-119. 직접 입력은 0)
    public record Saved(SaveResult result , BodyCompCheck.Result checked , int imported) {

        public Saved(SaveResult result , BodyCompCheck.Result checked){
            this(result , checked , 0);
        }
    }

    // 결과지 사진으로 넣을 때만 (JM-119): 결과지의 신장과 AI가 처음 읽은 값(JSON. 읽은 값이 서버에서 사라졌으면 null)
    // 결과지의 BMI는 결과지의 신장으로 계산한 값이라, 맞춰 보기 4번은 몸 정보의 키 대신 이 신장으로 본다 (못 읽었으면 몸 정보의 키)
    public record SheetPart(BigDecimal heightCm , String aiRead) {
    }

    // 고치기 화면: 측정과 맞춰 보기 4번에 쓸 키 (결과지 사진으로 넣은 측정은 결과지의 신장, 아니면 몸 정보의 키)
    public record CompView(BodyComposition comp , BigDecimal heightCm) {
    }

    // 이 회원에게 측정이 하나라도 있는지 (없으면 입력 화면에 동의 칸을 보인다)
    @Transactional(readOnly = true)
    public boolean hasAny(Long memberId){
        return bodyCompositionRepository.countByMemberId(memberId) > 0;
    }

    @Transactional(readOnly = true)
    public Optional<CompView> view(Long memberId , Long id){
        return bodyCompositionRepository.findByIdAndMemberId(id , memberId)
                .map(comp -> new CompView(comp , comp.getSheetHeightCm() != null ? comp.getSheetHeightCm() : heightOf(memberId)));
    }

    // 측정을 넣거나(id가 null) 고친다
    // 회원 줄을 먼저 잠근다(for update): 같은 회원의 저장 둘이 같이 와도 같은 검사일시가 두 줄 생기지 않고(고유 인덱스도 막는다),
    // 저장하는 사이 탈퇴했으면 회원 줄이 없어서 저장하지 않는다 (몸 정보의 저장과 같다)
    // accept: 맞춰 보기에 걸린 칸을 확인하고 "이대로 저장"을 눌렀는지
    @Transactional
    public Saved save(Long memberId , Long id , BodyCompValues entered , boolean consent , boolean accept){
        return store(memberId , id , entered , consent , accept , null);
    }

    // 결과지 사진으로 넣기 (JM-119, 영양 기준 자료 6.3의 4, 5): 회원이 확인한 값을 PHOTO로 저장하고, 고르면 신체변화의 지난 측정도 HISTORY로 넣는다
    // 지난 측정은 지금 측정이 저장됐을 때만 넣는다 (같은 트랜잭션이라 하나가 실패하면 둘 다 남지 않는다)
    @Transactional
    public Saved savePhoto(Long memberId , BodyCompValues entered , boolean consent , boolean accept , SheetPart sheet , List<SheetValues.HistoryLine> history){
        Saved saved = store(memberId , null , entered , consent , accept , sheet);
        if(saved.result() != SaveResult.SAVED || history.isEmpty()){
            return saved;
        }
        return new Saved(SaveResult.SAVED , saved.checked() , importHistory(memberId , history , entered.measuredAt().toLocalDate()));
    }

    // 측정이 있는 날들 (결과지 확인 화면이 신체변화의 줄마다 "이미 있어요"를 보인다. 넣을 때는 importHistory가 다시 본다)
    @Transactional(readOnly = true)
    public Set<LocalDate> measuredDays(Long memberId){
        Set<LocalDate> days = new HashSet<>();
        for(BodyComposition row : bodyCompositionRepository.findByMemberIdOrderByMeasuredAtDesc(memberId)){
            days.add(row.getMeasuredAt().toLocalDate());
        }
        return days;
    }

    // 확인 화면이 맞춰 볼 키: 결과지의 신장이 있으면 그것, 없으면 몸 정보의 키 (savePhoto와 같다)
    @Transactional(readOnly = true)
    public BigDecimal heightForSheet(Long memberId , BigDecimal sheetHeightCm){
        return sheetHeightCm != null ? sheetHeightCm : heightOf(memberId);
    }

    // 넣기와 고치기. sheet가 있으면 결과지 사진으로 넣는 것 (없으면 직접 입력)
    private Saved store(Long memberId , Long id , BodyCompValues entered , boolean consent , boolean accept , SheetPart sheet){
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
        // 맞춰 보기 4번의 키: 결과지의 신장 (넣는 결과지의 것, 고치는 측정에 남은 것), 없으면 몸 정보의 키
        BigDecimal heightCm = heightOf(memberId);
        if(sheet != null && sheet.heightCm() != null){
            heightCm = sheet.heightCm();
        }
        else if(comp != null && comp.getSheetHeightCm() != null){
            heightCm = comp.getSheetHeightCm();
        }
        BodyCompCheck.Result checked = BodyCompCheck.check(entered , heightCm);
        // 결과지 사진의 검사일에 다른 결과지의 신체변화에서 가져온 지난 측정이 있으면, 그 줄을 이 결과지의 값으로 채운다
        // (지난 측정은 체중, 골격근량, 체지방률뿐이다. 최근 결과지부터 넣은 회원이 그 전 결과지를 넣어도 "이미 있어요"에 막히지 않게)
        BodyComposition fromHistory = null;
        if(sheet != null && comp == null){
            fromHistory = historyRowOf(memberId , entered.measuredAt());
        }
        if(comp == null && fromHistory == null){
            long count = bodyCompositionRepository.countByMemberId(memberId);
            // 동의는 첫 측정을 넣을 때 받는다. 그사이 다른 탭에서 모두 지웠으면 다시 동의해야 한다
            if(count == 0 && !consent){
                return new Saved(SaveResult.NEED_CONSENT , checked);
            }
            if(count >= MAX_PER_MEMBER){
                return new Saved(SaveResult.TOO_MANY , checked);
            }
        }
        // 같은 검사일시의 다른 줄 (채울 지난 측정 줄은 빼고 본다. 그 줄의 시각이 달라 이 검사일시로 옮길 때도 다른 줄과 겹치지 않게)
        Long except = id != null ? id : (fromHistory != null ? fromHistory.getId() : 0L);
        if(bodyCompositionRepository.existsByMemberIdAndMeasuredAtAndIdNot(memberId , entered.measuredAt() , except)){
            return new Saved(SaveResult.DUPLICATE , checked);
        }
        if(!checked.mismatches().isEmpty() && !accept){
            return new Saved(SaveResult.LOOK , checked);
        }
        boolean first = comp == null && fromHistory == null;
        if(fromHistory != null){
            comp = fromHistory;
        }
        else if(first){
            comp = new BodyComposition(memberId , sheet == null ? CompSource.MANUAL : CompSource.PHOTO);
        }
        comp.change(checked.values() , checked.computed() , checked.flags());
        if(sheet != null){
            comp.readFromSheet(sheet.aiRead() , sheet.heightCm());
        }
        bodyCompositionRepository.save(comp);
        log.info("Body composition saved: memberId={}, id={}, created={}, source={}, flags={}" , memberId , comp.getId() , first , comp.getSource() ,
                checked.flags());
        return new Saved(SaveResult.SAVED , checked);
    }

    // 결과지 사진의 검사일에 채울 지난 측정 줄: 같은 검사일시의 지난 측정 줄, 없으면 그날의 줄이 지난 측정 줄 하나뿐일 때 그 줄
    // (신체변화의 시각을 다르게 읽었거나 시각 없이 넣은 줄도 같은 측정으로 본다. 그날 다른 측정도 있으면 채우지 않고 새 줄로 넣는다)
    private BodyComposition historyRowOf(Long memberId , LocalDateTime measuredAt){
        LocalDate day = measuredAt.toLocalDate();
        List<BodyComposition> rows = bodyCompositionRepository.findByMemberIdAndMeasuredAtGreaterThanEqualAndMeasuredAtLessThan(memberId , day.atStartOfDay() ,
                day.plusDays(1).atStartOfDay());
        for(BodyComposition row : rows){
            if(row.getMeasuredAt().equals(measuredAt)){
                return row.getSource() == CompSource.HISTORY ? row : null;
            }
        }
        if(rows.size() == 1 && rows.get(0).getSource() == CompSource.HISTORY){
            return rows.get(0);
        }
        return null;
    }

    // 결과지의 신체변화에서 지난 측정을 넣는다 (영양 기준 자료 6.3의 5). 측정이 이미 있는 날은 건너뛴다 (방금 저장한 지금 측정의 날도)
    // 검사일(lastDay) 뒤의 줄도 건너뛴다: 신체변화는 그 결과지의 검사에서 끝나므로 뒤의 날짜는 잘못 읽은 것이다 (PR 전 검토)
    // 세 값(체중, 골격근량, 체지방률)뿐이라 제지방량만 계산해 채운다 (BMI는 그때의 키를 몰라서 채우지 않는다). 한 회원의 측정 수 상한에서 멈춘다
    private int importHistory(Long memberId , List<SheetValues.HistoryLine> lines , LocalDate lastDay){
        List<BodyComposition> rows = bodyCompositionRepository.findByMemberIdOrderByMeasuredAtDesc(memberId);
        Set<LocalDate> days = new HashSet<>();
        for(BodyComposition row : rows){
            days.add(row.getMeasuredAt().toLocalDate());
        }
        long count = rows.size();
        int imported = 0;
        for(SheetValues.HistoryLine line : lines){
            if(count >= MAX_PER_MEMBER){
                break;
            }
            LocalDate day = line.measuredAt().toLocalDate();
            if(day.isAfter(lastDay) || !days.add(day)){
                continue;
            }
            BodyCompValues values = new BodyCompValues(line.measuredAt() , null , line.weightKg() , line.skeletalMuscleKg() , null , line.bodyFatPct() , null ,
                    null , null , null , null , null , null , null , null , null , null);
            BodyCompCheck.Result checked = BodyCompCheck.check(values , null);
            BodyComposition comp = new BodyComposition(memberId , CompSource.HISTORY);
            comp.change(checked.values() , checked.computed() , checked.flags());
            bodyCompositionRepository.save(comp);
            count++;
            imported++;
        }
        log.info("Body composition history imported: memberId={}, offered={}, imported={}" , memberId , lines.size() , imported);
        return imported;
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
        // 확인 화면에서 쓰려고 서버 메모리에 둔 읽은 값도 함께 지운다 (동의를 거두는 것과 같아서)
        bodySheetService.forget(memberId);
        log.info("Body compositions deleted: memberId={}, deleted={}" , memberId , deleted);
        return deleted;
    }

    private BigDecimal heightOf(Long memberId){
        return memberBodyRepository.findById(memberId).map(MemberBody::getHeightCm).orElse(null);
    }
}
