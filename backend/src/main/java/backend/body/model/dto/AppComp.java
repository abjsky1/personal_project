package backend.body.model.dto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

import backend.body.model.vo.BodyCompCheck;

// 앱의 체성분 측정 하나 (JM-147, 웹의 체성분 측정 화면 /me/body/compositions/{id}): 고치기 화면의 칸과 맞춰 본 결과
// id: 측정 번호 / form: 칸의 값 (칸 이름 → 웹 화면의 칸과 같은 글자. 비운 칸은 null. 서버가 채운 칸도 비워 두고 check.computed로 보인다)
// check: 저장 단추를 눌렀을 때와 똑같이 맞춰 본 결과 (BodyCompController.recheck)
public record AppComp(Long id , Map<String,String> form , Check check) {

    // 칸 이름 (웹 화면의 차례. 앱이 저장할 때도 같은 이름으로 보낸다, BodyCompForm)
    public static final List<String> FIELDS = List.of("measuredDate" , "measuredTime" , "weightKg" , "skeletalMuscleKg" , "bodyFatKg" , "bodyFatPct" ,
            "fatFreeMassKg" , "bmrKcal" , "visceralFatLevel" , "waistCm" , "waistHipRatio" , "totalBodyWaterL" , "proteinKg" , "mineralKg" , "bmi" ,
            "inbodyScore" , "phaseAngleDeg" , "deviceModel");

    // 칸을 채우고 맞춰 본 결과 (웹 화면의 ${checked}와 같은 값)
    // computed: 비워 두어 서버가 계산한 칸의 값 (칸 이름 → "20.9". 화면은 그 칸 아래에 "비워 두어 계산한 값"으로 보인다)
    // mismatches: 어긋난 검사 (no: 영양 기준 자료 6.2의 번호, message: 문구, fields: 노랗게 하고 "확인"을 붙일 칸)
    public record Check(Map<String,String> computed , List<BodyCompCheck.Mismatch> mismatches) {

        public static Check of(BodyCompCheck.Result result){
            Map<String,String> computed = new LinkedHashMap<>();
            for(String field : result.computed()){
                computed.put(field , result.computedValue(field));
            }
            return new Check(computed , result.mismatches());
        }
    }

    // form: 칸의 값 (BodyCompForm.from) / checked: 맞춰 본 결과
    public static AppComp of(Long id , BodyCompForm form , BodyCompCheck.Result checked){
        return new AppComp(id , formOf(form) , Check.of(checked));
    }

    // 칸 이름 → 칸의 글자 (FIELDS의 차례. 앱의 결과지 확인도 쓴다, JM-149)
    public static Map<String,String> formOf(BodyCompForm form){
        // BeanWrapper: 이름으로 칸의 값을 읽는다 (getWeightKg 등을 칸마다 부르는 것과 같다)
        BeanWrapper wrapper = new BeanWrapperImpl(form);
        Map<String,String> values = new LinkedHashMap<>();
        for(String field : FIELDS){
            values.put(field , (String) wrapper.getPropertyValue(field));
        }
        return values;
    }
}
