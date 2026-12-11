package backend.body.model.vo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import backend.body.model.entity.BodyCompValues;

// 체성분 맞춰 보기와 계산한 칸 (JM-118, 영양 기준 자료 6.2, 우리 규칙)
// 결과지의 숫자는 서로 맞물려 있어서, 어긋나면 잘못 넣었거나 잘못 읽은 칸이 있다. 어긋나도 저장은 받는다 (결과지가 맞을 수도 있다)
// 비워 둔 칸 가운데 계산할 수 있는 것(제지방량, 체지방률, BMI)은 먼저 채우고, 채운 값으로 맞춰 본다
// 허용 폭은 결과지의 반올림 몫으로 잡았다. 값을 바꿀 때는 영양 기준 자료 6.2부터 고친다
public final class BodyCompCheck {

    static final BigDecimal SUM_GAP = new BigDecimal("0.3");
    static final BigDecimal FAT_FREE_GAP = new BigDecimal("0.2");
    static final BigDecimal FAT_PCT_GAP = new BigDecimal("0.3");
    static final BigDecimal BMI_GAP = new BigDecimal("0.2");
    static final BigDecimal BMR_GAP = new BigDecimal("3");

    // 기초대사량 = 370 + 21.6 × 제지방량 (영양 기준 자료의 B1. 시험 결과지 InBody270S의 기초대사량이 이 식으로 나왔다)
    public static final BigDecimal BMR_BASE = new BigDecimal("370");
    public static final BigDecimal BMR_PER_FAT_FREE_KG = new BigDecimal("21.6");

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private BodyCompCheck(){
    }

    // no: 검사 번호 (영양 기준 자료 6.2의 1 ~ 5) / message: 화면에 보일 문구 / fields: 노랗게 표시할 칸 이름
    public record Mismatch(int no , String message , List<String> fields) {
    }

    // values: 칸을 채운 값 / computed: 서버가 채운 칸 이름 / mismatches: 어긋난 검사
    public record Result(BodyCompValues values , List<String> computed , List<Mismatch> mismatches) {

        public List<Integer> flags(){
            return mismatches.stream().map(Mismatch::no).toList();
        }

        // 노랗게 표시할 칸인지 (화면에서 칸마다 묻는다)
        public boolean flagged(String field){
            return mismatches.stream().anyMatch(mismatch -> mismatch.fields().contains(field));
        }

        public boolean isComputed(String field){
            return computed.contains(field);
        }

        // 서버가 채운 칸의 값 ("54.4"). 채울 수 있는 칸(제지방량, 체지방률, BMI)이 아니면 null
        public String computedValue(String field){
            BigDecimal value = switch(field){
                case "fatFreeMassKg" -> values.fatFreeMassKg();
                case "bodyFatPct" -> values.bodyFatPct();
                case "bmi" -> values.bmi();
                default -> null;
            };
            return value == null ? null : value.toPlainString();
        }
    }

    // entered: 회원이 넣은 값 / heightCm: 몸 정보의 키 (없으면 null. BMI를 채우거나 맞춰 볼 때만 쓴다)
    public static Result check(BodyCompValues entered , BigDecimal heightCm){
        List<String> computed = new ArrayList<>();
        BigDecimal weight = entered.weightKg();
        BigDecimal fatKg = entered.bodyFatKg();

        // 제지방량 = 체중 - 체지방량. 체지방량이 없으면 체중 × (1 - 체지방률 ÷ 100)
        BigDecimal fatFree = entered.fatFreeMassKg();
        if(fatFree == null && weight != null){
            if(fatKg != null && fatKg.compareTo(weight) < 0){
                fatFree = weight.subtract(fatKg);
            }
            else if(entered.bodyFatPct() != null){
                fatFree = weight.multiply(HUNDRED.subtract(entered.bodyFatPct())).divide(HUNDRED , 1 , RoundingMode.HALF_UP);
            }
            if(fatFree != null){
                computed.add("fatFreeMassKg");
            }
        }
        // 체지방률 = 체지방량 ÷ 체중 × 100
        BigDecimal fatPct = entered.bodyFatPct();
        if(fatPct == null && weight != null && fatKg != null && fatKg.compareTo(weight) < 0){
            fatPct = fatKg.multiply(HUNDRED).divide(weight , 1 , RoundingMode.HALF_UP);
            computed.add("bodyFatPct");
        }
        // BMI = 체중 ÷ 키(m)²
        BigDecimal bmi = entered.bmi();
        if(bmi == null && weight != null && heightCm != null){
            bmi = bmiOf(weight , heightCm , 1);
            computed.add("bmi");
        }
        BodyCompValues values = entered.withComputed(fatFree , fatPct , bmi);
        return new Result(values , computed , mismatchesOf(values , heightCm));
    }

    // 칸을 채운 값으로 맞춰 본다 (고치기 화면은 저장한 값으로 다시 맞춰 본다)
    public static List<Mismatch> mismatchesOf(BodyCompValues v , BigDecimal heightCm){
        List<Mismatch> found = new ArrayList<>();
        BigDecimal weight = v.weightKg();
        // 1. 체수분 + 단백질 + 무기질 + 체지방량 = 체중 (결과지에 "모두 합하면 체중"이라고 적혀 있다)
        if(weight != null && v.totalBodyWaterL() != null && v.proteinKg() != null && v.mineralKg() != null && v.bodyFatKg() != null){
            BigDecimal sum = v.totalBodyWaterL().add(v.proteinKg()).add(v.mineralKg()).add(v.bodyFatKg());
            if(apart(sum , weight , SUM_GAP)){
                found.add(new Mismatch(1 , "체수분 + 단백질 + 무기질 + 체지방량(합 " + plain(sum) + " kg)이 체중(" + plain(weight) + " kg)과 0.3 kg 넘게 달라요." ,
                        List.of("totalBodyWaterL" , "proteinKg" , "mineralKg" , "bodyFatKg" , "weightKg")));
            }
        }
        // 2. 체중 - 체지방량 = 제지방량
        if(weight != null && v.bodyFatKg() != null && v.fatFreeMassKg() != null){
            BigDecimal fatFree = weight.subtract(v.bodyFatKg());
            if(apart(fatFree , v.fatFreeMassKg() , FAT_FREE_GAP)){
                found.add(new Mismatch(2 , "체중 - 체지방량(" + plain(fatFree) + " kg)이 제지방량(" + plain(v.fatFreeMassKg()) + " kg)과 0.2 kg 넘게 달라요." ,
                        List.of("weightKg" , "bodyFatKg" , "fatFreeMassKg")));
            }
        }
        // 3. 체지방량 ÷ 체중 × 100 = 체지방률
        if(weight != null && v.bodyFatKg() != null && v.bodyFatPct() != null){
            BigDecimal pct = v.bodyFatKg().multiply(HUNDRED).divide(weight , 2 , RoundingMode.HALF_UP);
            if(apart(pct , v.bodyFatPct() , FAT_PCT_GAP)){
                found.add(new Mismatch(3 , "체지방량 ÷ 체중으로 구한 값(" + plain(pct.setScale(1 , RoundingMode.HALF_UP)) + "%)이 체지방률(" + plain(v.bodyFatPct())
                        + "%)과 0.3%p 넘게 달라요." , List.of("bodyFatKg" , "weightKg" , "bodyFatPct")));
            }
        }
        // 4. 체중 ÷ 키(m)² = BMI (키는 몸 정보의 값. 결과지 사진으로 넣은 측정은 결과지의 신장, JM-119)
        if(weight != null && v.bmi() != null && heightCm != null){
            BigDecimal bmi = bmiOf(weight , heightCm , 2);
            if(apart(bmi , v.bmi() , BMI_GAP)){
                found.add(new Mismatch(4 , "체중 ÷ 키²로 구한 값(" + plain(bmi.setScale(1 , RoundingMode.HALF_UP)) + ", 키 " + plain(heightCm) + " cm)이 BMI("
                        + plain(v.bmi()) + ")와 0.2 넘게 달라요." , List.of("weightKg" , "bmi")));
            }
        }
        // 5. 370 + 21.6 × 제지방량 = 기초대사량 (기종에 따라 다른 식을 쓸 수 있다)
        if(v.fatFreeMassKg() != null && v.bmrKcal() != null){
            BigDecimal bmr = bmrOf(v.fatFreeMassKg());
            if(apart(bmr , BigDecimal.valueOf(v.bmrKcal()) , BMR_GAP)){
                found.add(new Mismatch(5 , "370 + 21.6 × 제지방량으로 구한 값(" + String.format(Locale.KOREA , "%,d" , bmr.setScale(0 , RoundingMode.HALF_UP).intValue()) + " kcal)이 기초대사량("
                        + String.format(Locale.KOREA , "%,d" , v.bmrKcal()) + " kcal)과 3 kcal 넘게 달라요. 기종에 따라 다른 식을 쓸 수도 있어요." , List.of("fatFreeMassKg" , "bmrKcal")));
            }
        }
        return found;
    }

    // 370 + 21.6 × 제지방량 (버리지 않은 값)
    public static BigDecimal bmrOf(BigDecimal fatFreeKg){
        return BMR_BASE.add(BMR_PER_FAT_FREE_KG.multiply(fatFreeKg));
    }

    private static BigDecimal bmiOf(BigDecimal weightKg , BigDecimal heightCm , int scale){
        BigDecimal heightM = heightCm.divide(HUNDRED);
        return weightKg.divide(heightM.multiply(heightM) , scale , RoundingMode.HALF_UP);
    }

    // 허용 폭보다 크게 다른지 (폭과 같으면 맞은 것으로 본다)
    private static boolean apart(BigDecimal a , BigDecimal b , BigDecimal gap){
        return a.subtract(b).abs().compareTo(gap) > 0;
    }

    private static String plain(BigDecimal value){
        return value.stripTrailingZeros().toPlainString();
    }
}
