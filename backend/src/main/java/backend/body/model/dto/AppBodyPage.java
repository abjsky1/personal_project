package backend.body.model.dto;

import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Goal;
import backend.body.model.entity.MemberBody;
import backend.body.model.entity.Sex;
import backend.body.model.entity.WorkStyle;
import backend.body.model.vo.Kdri2025;

// 앱의 마이페이지 몸 탭 (JM-144, 기획서 20.10의 6): 웹의 몸 화면(/me/body, my-body.jsp)의 하루 권장량 상자와 몸 정보 칸
// 상자의 문장은 웹 화면과 같은 글자를 여기서 만들어 보낸다. 앱은 받은 대로 그리므로, 문구를 고칠 때 앱을 새로 내지 않아도 된다
// (BodyScreensTest가 같은 회원의 웹 화면에 이 문장들이 그대로 있는지 본다)
// 칼로리는 정수로 보내고 앱이 세 자리마다 쉼표를 찍는다 (내 기록의 AppMyDay와 같다)
//
// target: 하루 권장량 상자 (권장량이 없으면 null. 앱은 "아직 권장량이 없어요"를 보인다)
// nextHint: 다음 단계로 가려면 무엇을 넣으면 되는지, 또는 권장량이 없는 까닭 (MyTarget.hint). 단계 2면 null
// form: 칸의 값 (저장한 몸 정보. 없으면 모두 null) / hasBody: 저장한 몸 정보가 있는지 (없으면 앱이 동의 칸을 보인다)
// consentedOn: 몸 정보에 동의한 날 ("2026년 12월 10일". 몸 정보가 없으면 null)
// weightCompHint: 몸무게 칸 아래의 안내 (권장량에 체성분 측정의 체중을 넣는 동안만. 아니면 null)
// hasComps: 체성분 측정이 있는지 (몸 정보 지우기 안내의 끝 문장을 고른다)
// compHint: 체성분 칸의 안내 (웹 체성분 칸의 측정 목록 아래 문장과 같은 글자와 조건. 상자에 체성분 기준 줄이 있으면 null)
// yearFrom, yearTo: 출생 연도 칸의 범위 / adultAge: 권장량이 나오는 나이 (19)
// choices: 고르는 칸의 값과 이름 (웹 화면처럼 서버의 목록 그대로)
// notice: 저장과 지우기의 결과 문구 ("몸 정보를 저장했어요." 등, 웹 화면 맨 위의 알림과 같다). 열기만 했으면 null
// 체성분 (JM-147, 웹 몸 화면의 체성분 칸과 같은 값):
// comps: 측정 목록 (최근부터, 웹의 목록 한 줄과 같은 CompRow) / compChart: 변화 그래프 (측정이 둘보다 적거나 값이 둘 이상인 그래프가 없으면 null)
// compNotice: 체성분 넣기, 고치기, 지우기의 결과 문구 ("체성분 측정을 저장했어요." 등, 웹 체성분 칸의 알림과 같다). 아니면 null
public record AppBodyPage(
        Target target ,
        String nextHint ,
        Form form ,
        boolean hasBody ,
        String consentedOn ,
        String weightCompHint ,
        boolean hasComps ,
        String compHint ,
        int yearFrom ,
        int yearTo ,
        int adultAge ,
        Choices choices ,
        String notice ,
        List<CompRow> comps ,
        Chart compChart ,
        String compNotice) {

    // "2026년 12월 10일" (몸 정보에 동의한 날. 웹 BodyController의 CONSENTED와 같다)
    private static final DateTimeFormatter CONSENTED = DateTimeFormatter.ofPattern("yyyy년 M월 d일").withZone(ZoneId.of("Asia/Seoul"));

    // 근력운동 칸의 값과 이름 (웹 화면에 적힌 그대로. 서버는 YES와 NO만 받는다, BodyForm.check)
    private static final List<Choice> STRENGTH = List.of(new Choice("YES" , "네") , new Choice("NO" , "아니요"));

    // 하루 권장량 상자
    // kcal: 하루 칼로리 / goalLabel: 칼로리 옆의 목표 ("감량", "근육 늘리기". 건강 유지면 null)
    // lines: 점 목록 둘 (단백질과 탄수화물, 에너지 비율) / hints: 그 아래 안내 (어떻게 구했는지, 몸무게를 어느 측정에서 가져왔는지)
    // goalNotes: 목표를 어떻게 넣었는지 (건강 유지면 빈 목록) / comp: 체성분 기준 둘째 줄 (기초대사량이나 제지방량이 있는 측정이 없으면 null)
    public record Target(int kcal , String goalLabel , List<String> lines , List<String> hints , List<String> goalNotes , Comp comp) {
    }

    // 체성분 기준 하루 칼로리와 그 안내
    public record Comp(int kcal , String hint) {
    }

    // 칸의 값 (웹의 BodyForm과 같은 이름과 글자. 저장할 때도 같은 이름으로 보낸다)
    public record Form(String sex , String birthYear , String heightCm , String weightKg , String workStyle , String exerciseBand ,
            String strengthTraining , String goal) {
    }

    // 고르는 칸 하나의 보내는 값 ("SITTING")과 화면의 이름 ("하루 대부분 앉아서 지내요")
    public record Choice(String value , String label) {
    }

    // 고르는 칸들 (화면의 차례: 성별, 하루를 어떻게 보내나요, 운동, 근력운동, 목표)
    public record Choices(List<Choice> sex , List<Choice> workStyle , List<Choice> exerciseBand , List<Choice> strengthTraining , List<Choice> goal) {
    }

    // 체성분 변화 그래프 (웹의 CompChart와 같은 값. 점의 자리는 글자 대신 숫자로 보내고, 선은 앱이 점을 차례대로 이어 그린다)
    // firstDay, lastDay: 가로축 양 끝의 날 / series: 체중, 골격근량, 체지방률 가운데 값이 둘 이상인 것
    public record Chart(String firstDay , String lastDay , List<Series> series) {
    }

    // name: 이름 / latest: 가장 최근 값 ("68.0 kg") / change: 첫 점과 견준 문구 ("12월 1일보다 -2.1 kg") / dots: 점 (왼쪽이 오래된 측정)
    public record Series(String name , String latest , String change , List<Dot> dots) {
    }

    // x, y: 그래프 상자 안의 자리 (%, 왼쪽 위가 0) / label: 날짜와 값 ("12월 5일 68.0 kg". 웹은 점에 마우스를 올리면 보인다)
    public record Dot(double x , double y , String label) {
    }

    // 웹 BodyController.addPage와 같은 값으로 만든다
    // page: 몸 정보와 측정 / basis: 권장량에 넣은 몸의 값 / myTarget: 권장량과 안내 / compTarget: 체성분 기준 (없으면 null)
    // hasCompBase: 기초대사량이나 제지방량을 구할 수 있는 측정이 있는지 (웹의 hasCompBase, BodyService.latestForTarget이 null이 아닌지)
    // thisYear: 출생 연도 칸의 범위를 정할 올해 (한국 날짜. 측정의 날짜에 해를 붙일지도 고른다) / notice: 결과 문구 (없으면 null)
    // compNotice: 체성분의 결과 문구 (없으면 null)
    public static AppBodyPage of(BodyPage page , BodyBasis basis , MyTarget myTarget , CompTarget compTarget , boolean hasCompBase , int thisYear ,
            String notice , String compNotice){
        BodyForm form = BodyForm.from(page.body().map(MemberBody::values).orElse(null));
        String consentedOn = page.body().map(body -> CONSENTED.format(body.getConsentedAt())).orElse(null);
        return new AppBodyPage(
                targetOf(myTarget , basis , compTarget) ,
                myTarget.hint() ,
                new Form(form.getSex() , form.getBirthYear() , form.getHeightCm() , form.getWeightKg() , form.getWorkStyle() , form.getExerciseBand() ,
                        form.getStrengthTraining() , form.getGoal()) ,
                page.body().isPresent() ,
                consentedOn ,
                weightCompHintOf(basis) ,
                !page.comps().isEmpty() ,
                compHintOf(page , myTarget , compTarget , hasCompBase) ,
                thisYear - BodyForm.OLDEST_AGE ,
                thisYear - BodyForm.YOUNGEST_AGE ,
                Kdri2025.ADULT_AGE ,
                new Choices(
                        Arrays.stream(Sex.values()).map(sex -> new Choice(sex.name() , sex.getLabel())).toList() ,
                        Arrays.stream(WorkStyle.values()).map(style -> new Choice(style.name() , style.getLabel())).toList() ,
                        Arrays.stream(ExerciseBand.values()).map(band -> new Choice(band.name() , band.getLabel())).toList() ,
                        STRENGTH ,
                        Arrays.stream(Goal.values()).map(goal -> new Choice(goal.name() , goal.getLabel())).toList()) ,
                notice ,
                page.comps().stream().map(comp -> CompRow.of(comp , thisYear)).toList() ,
                chartOf(CompChart.of(page.comps() , thisYear)) ,
                compNotice);
    }

    // 웹의 그래프 값을 앱의 모양으로 (점의 자리 "12.5"를 숫자 12.5로. 웹이 SVG에 쓰는 선의 글자는 보내지 않는다)
    private static Chart chartOf(CompChart chart){
        if(chart == null){
            return null;
        }
        List<Series> series = new ArrayList<>();
        for(CompChart.Series one : chart.series()){
            List<Dot> dots = new ArrayList<>();
            for(CompChart.Dot dot : one.dots()){
                dots.add(new Dot(Double.parseDouble(dot.x()) , Double.parseDouble(dot.y()) , dot.label()));
            }
            series.add(new Series(one.name() , one.latest() , one.change() , dots));
        }
        return new Chart(chart.firstDay() , chart.lastDay() , series);
    }

    // 하루 권장량 상자의 문장 (my-body.jsp의 body-target과 같은 글자. 숫자는 EL처럼 그대로, 칼로리 안의 숫자만 쉼표를 찍는다)
    private static Target targetOf(MyTarget myTarget , BodyBasis basis , CompTarget compTarget){
        DailyTarget target = myTarget.target();
        if(target == null){
            return null;
        }
        String goalLabel = target.goal() != null && target.goal() != Goal.MAINTAIN ? target.goal().getLabel() : null;
        List<String> lines = List.of(
                "단백질 " + target.proteinG() + " g 이상, 탄수화물 " + target.carbsMinG() + " g 이상" ,
                "에너지 비율: 탄수화물 " + target.carbsFrom() + " ~ " + target.carbsTo() + "%, 단백질 " + target.proteinFrom() + " ~ " + target.proteinTo()
                        + "%, 지방 " + target.fatFrom() + " ~ " + target.fatTo() + "%");

        List<String> hints = new ArrayList<>();
        if(target.basis() == DailyTarget.Basis.TABLE){
            hints.add("2025 한국인 영양소 섭취기준 표의 값이에요 (" + target.ageBand() + " " + target.sex().getLabel() + "의 기준 키와 몸무게, "
                    + target.level().getLabel() + ").");
        }
        else{
            String formula = "2025 한국인 영양소 섭취기준의 식에 내 나이, 키, 몸무게와 활동(" + target.level().getLabel() + ")을 넣었어요. 섭취기준처럼 100 kcal 단위로 버려요.";
            if(target.goal() == Goal.MAINTAIN){
                formula += " 단백질은 몸무게 1 kg에 0.9125 g이에요.";
            }
            hints.add(formula);
            // 체중은 몸 정보와 체성분 측정 가운데 더 최근의 것 (JM-118, 기획서 20.3)
            if(basis.weightComp() != null){
                String weightFrom = "몸무게는 " + basis.weightDay() + " 체성분 측정의 " + basis.weightComp().getWeightKg() + " kg을 넣었어요.";
                if(basis.bodyWeight() == null){
                    weightFrom += " 몸 정보에 몸무게가 없어서예요.";
                }
                else{
                    weightFrom += " 몸 정보에 넣은 몸무게(" + basis.bodyWeight() + " kg)보다 최근이라서예요.";
                }
                hints.add(weightFrom);
            }
        }
        return new Target(target.kcal() , goalLabel , lines , hints , myTarget.goalNotes() , compOf(compTarget));
    }

    // 체성분 기준 둘째 줄 (JM-118, 영양 기준 자료 6절): 기초대사량 × 활동 단계의 PAL. 섭취기준의 값이 기준이고 이 값은 참고
    private static Comp compOf(CompTarget comp){
        if(comp == null){
            return null;
        }
        String hint = comp.measuredLabel() + " 측정의 기초대사량 " + count(comp.bmrKcal()) + " kcal"
                + (comp.bmrFromSheet() ? "(결과지의 값)" : "(제지방량 " + comp.fatFreeMassKg() + " kg으로 구함)")
                + "에 활동(" + comp.levelLabel() + ")의 PAL " + comp.pal() + "를 곱했어요.";
        if(comp.reducedKcal() > 0){
            hint += " 감량으로 " + count(comp.reducedKcal()) + " kcal를 줄였어요.";
        }
        hint += " 근육이 많으면 높게, 체지방이 많으면 낮게 나와요. 위의 권장량이 기준이고, 이 값은 내 체성분으로 본 참고 값이에요.";
        return new Comp(comp.kcal() , hint);
    }

    // 체성분 칸의 안내: my-body.jsp의 체성분 칸에서 측정 목록 아래에 고르는 문장과 같은 조건, 같은 글자
    // 측정이 없으면 없다는 안내, 위의 권장량이 없으면 권장량이 나오면 함께 보인다는 안내 (권장량이 없는 까닭은 상자의 nextHint에 있다),
    // 체성분 기준만 없으면 넣을 칸이 없어서인지(제지방량이나 기초대사량이 있는 측정이 없음), 식의 값이 하루 800 kcal 이하라서인지. 기준 줄이 있으면 null
    private static String compHintOf(BodyPage page , MyTarget myTarget , CompTarget compTarget , boolean hasCompBase){
        if(page.comps().isEmpty()){
            return "아직 넣은 측정이 없어요.";
        }
        if(myTarget.target() == null){
            return "위의 하루 권장량이 나오면 체성분 기준 하루 칼로리도 함께 보여 드려요.";
        }
        if(compTarget != null){
            return null;
        }
        if(!hasCompBase){
            return "제지방량이나 기초대사량(또는 체중과 체지방률)을 넣으면 체성분 기준 하루 칼로리가 나와요.";
        }
        return "최근 측정으로 구한 체성분 기준이 하루 800 kcal 이하라서 보여 드리지 않아요. 결과지의 값을 한 번 더 확인해 주세요.";
    }

    // 몸무게 칸 아래의 안내: 측정의 체중을 쓰는 동안 (몸무게 칸을 바꿔 저장해야 칸의 값으로 돌아간다)
    private static String weightCompHintOf(BodyBasis basis){
        if(basis.weightComp() == null){
            return null;
        }
        return "권장량에는 더 최근인 " + basis.weightDay() + " 체성분 측정의 체중(" + basis.weightComp().getWeightKg()
                + " kg)을 넣고 있어요. 몸무게를 새로 넣어 저장하면 그 값을 써요.";
    }

    // 세 자리마다 쉼표 (웹 화면의 fmt:formatNumber와 같은 글자. 예: 1,580)
    private static String count(int value){
        return NumberFormat.getIntegerInstance(Locale.KOREA).format(value);
    }
}
