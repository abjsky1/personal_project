package backend.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.Signature;
import java.time.Instant;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

// VAPID Authorization 머리 값(RFC 8292)을 만드는 VapidSigner를 검사한다
class VapidSignerTest {

    // RFC 8291 예시의 서버 키 쌍을 VAPID 키로 빌려 쓴다 (한 쌍인 것이 알려진 P-256 키)
    private static final String PUBLIC_KEY = WebPushCryptoTest.AS_PUBLIC;
    private static final String PRIVATE_KEY = WebPushCryptoTest.AS_PRIVATE;
    private static final String SUBJECT = "mailto:push@example.com";
    private static final Instant NOW = Instant.parse("2026-12-15T03:00:00Z");
    private static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/dXNlci1zdWJzY3JpcHRpb24:APA91b";

    private final VapidSigner signer = new VapidSigner(PUBLIC_KEY , PRIVATE_KEY , SUBJECT);

    @Test
    void 머리_값은_vapid_t_k_모양이고_k는_VAPID_공개_키다(){
        String header = signer.authorization(ENDPOINT , NOW);

        assertThat(header).startsWith("vapid t=").endsWith(", k=" + PUBLIC_KEY);
        assertThat(jwt(header).split("\\.")).hasSize(3);
    }

    @Test
    void aud는_구독_주소의_scheme과_host이고_포트가_적혀_있으면_포트까지다(){
        assertThat(claims(ENDPOINT)).contains("\"aud\":\"https://fcm.googleapis.com\"");
        assertThat(claims("https://updates.push.services.mozilla.com/wpush/v2/gAAAAABk")).contains("\"aud\":\"https://updates.push.services.mozilla.com\"");
        assertThat(claims("https://push.example.net:8443/push/JzLQ3raZJfFBR0aqvOMsLrt54w4rJUsV")).contains("\"aud\":\"https://push.example.net:8443\"");
    }

    @Test
    void JWT_머리와_내용은_정해진_모양이고_exp는_12시간_뒤다(){
        String[] parts = jwt(signer.authorization("https://web.push.apple.com/QGuQyavXutnMei" , NOW)).split("\\.");

        assertThat(text(parts[0])).isEqualTo("{\"typ\":\"JWT\",\"alg\":\"ES256\"}");
        long exp = NOW.getEpochSecond() + 12 * 60 * 60;
        assertThat(text(parts[1])).isEqualTo("{\"aud\":\"https://web.push.apple.com\",\"exp\":" + exp + ",\"sub\":\"mailto:push@example.com\"}");
    }

    @Test
    void 서명은_64바이트이고_DER로_되돌리면_VAPID_공개_키로_검증된다() throws Exception{
        // ECDSA 서명은 매번 달라진다. R이나 S의 맨 앞 비트가 1인 경우(DER에서 0x00이 붙는다)가 섞이도록 여러 번 서명한다
        for(int i = 0; i < 50; i++){
            String[] parts = jwt(signer.authorization(ENDPOINT , NOW.plusSeconds(i))).split("\\.");
            byte[] raw = WebPushCrypto.base64UrlDecode(parts[2]);
            assertThat(raw).hasSize(64);

            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(WebPushCrypto.publicKeyFromBytes(WebPushCrypto.base64UrlDecode(PUBLIC_KEY)));
            verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            assertThat(verifier.verify(rawToDer(raw))).isTrue();
        }
    }

    @Test
    void DER_서명의_부호용_0x00과_짧은_정수를_32바이트씩으로_맞춘다(){
        // R: 맨 앞 비트가 1이라 DER에서는 0x00을 붙인 33바이트
        byte[] r = new byte[32];
        Arrays.fill(r , (byte) 0x81);
        // S: 맨 앞 바이트가 0이라 DER에서는 앞의 0을 뗀 31바이트
        byte[] s = new byte[32];
        Arrays.fill(s , 1 , 32 , (byte) 0x22);
        byte[] raw = concat(r , s);
        byte[] der = rawToDer(raw);
        assertThat(der[3]).isEqualTo((byte) 33);
        assertThat(der[2 + 2 + 33 + 1]).isEqualTo((byte) 31);

        assertThat(VapidSigner.derToRaw(der)).isEqualTo(raw);
    }

    @Test
    void 짝이_맞지_않는_키는_받지_않는다(){
        // 공개 키는 RFC 예시의 브라우저 키, 개인 키는 서버 키
        assertThatThrownBy(() -> new VapidSigner(WebPushCryptoTest.UA_PUBLIC , PRIVATE_KEY , SUBJECT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VapidSigner(PUBLIC_KEY , WebPushCryptoTest.UA_PRIVATE , SUBJECT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 키_길이와_subject가_틀리면_받지_않는다(){
        String shortPublic = WebPushCrypto.base64UrlEncode(Arrays.copyOf(WebPushCrypto.base64UrlDecode(PUBLIC_KEY) , 64));
        String shortPrivate = WebPushCrypto.base64UrlEncode(Arrays.copyOf(WebPushCrypto.base64UrlDecode(PRIVATE_KEY) , 31));

        assertThatThrownBy(() -> new VapidSigner(shortPublic , PRIVATE_KEY , SUBJECT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VapidSigner(PUBLIC_KEY , shortPrivate , SUBJECT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VapidSigner(PUBLIC_KEY , PRIVATE_KEY , "push@example.com")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VapidSigner(PUBLIC_KEY , PRIVATE_KEY , "mailto:a\"b@example.com")).isInstanceOf(IllegalArgumentException.class);
    }

    // "vapid t=<JWT>, k=<키>" 에서 JWT만 꺼낸다
    private static String jwt(String header){
        return header.substring("vapid t=".length() , header.indexOf(", k="));
    }

    private String claims(String endpoint){
        return text(jwt(signer.authorization(endpoint , NOW)).split("\\.")[1]);
    }

    private static String text(String base64Url){
        return new String(WebPushCrypto.base64UrlDecode(base64Url) , StandardCharsets.UTF_8);
    }

    // R 32바이트 + S 32바이트를 자바가 검증하는 DER 모양으로 되돌린다
    // BigInteger.toByteArray()는 DER 정수와 같은 규칙(앞의 0 바이트를 빼고, 맨 앞 비트가 1이면 0x00을 붙인다)으로 적는다
    private static byte[] rawToDer(byte[] raw){
        byte[] r = new BigInteger(1 , Arrays.copyOfRange(raw , 0 , 32)).toByteArray();
        byte[] s = new BigInteger(1 , Arrays.copyOfRange(raw , 32 , 64)).toByteArray();
        ByteArrayOutputStream der = new ByteArrayOutputStream();
        der.write(0x30);
        der.write(2 + r.length + 2 + s.length);
        der.write(0x02);
        der.write(r.length);
        der.writeBytes(r);
        der.write(0x02);
        der.write(s.length);
        der.writeBytes(s);
        return der.toByteArray();
    }

    private static byte[] concat(byte[] a , byte[] b){
        byte[] joined = Arrays.copyOf(a , a.length + b.length);
        System.arraycopy(b , 0 , joined , a.length , b.length);
        return joined;
    }
}
