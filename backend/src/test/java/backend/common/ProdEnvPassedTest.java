package backend.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

// 운영 설정이 읽는 환경 변수는 deploy/compose.yaml이 app 컨테이너로 넘겨야 한다.
// 서버 .env는 compose.yaml의 ${...}를 채우는 데만 쓰여서, compose.yaml에 적지 않은 값은 .env에 넣어도 Spring에 닿지 않는다
// (회원 기능을 켜는 APP_MEMBER_ENABLED가 그랬다, 2026-12-08 JM-114)
class ProdEnvPassedTest {

    // ${DB_HOST}나 ${APP_MEMBER_ENABLED:false}의 이름 (대문자로 시작하고 대문자, 숫자, 밑줄)
    private static final Pattern ENV_NAME = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)");

    @Test
    void 운영_설정이_읽는_환경_변수는_compose가_app에_넘긴다() throws Exception{
        // 테스트는 backend 폴더에서 돈다
        String compose = Files.readString(Path.of("../deploy/compose.yaml"));
        List<String> missing = new ArrayList<>();
        for(String file : new String[] {"application.properties", "application-prod.properties"}){
            Matcher m = ENV_NAME.matcher(Files.readString(Path.of("src/main/resources/" + file)));
            while(m.find()){
                String name = m.group(1);
                if(!compose.contains("    " + name + ": ${" + name)){
                    missing.add(file + "의 " + name);
                }
            }
        }
        assertThat(missing).isEmpty();
    }
}
