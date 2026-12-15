package backend.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

// 웹 푸시 본문 암호화(RFC 8291)를 RFC 부록 A의 예시 값으로 검사하고, 브라우저 쪽에서 푸는 방향도 확인한다
class WebPushCryptoTest {

    // RFC 8291 부록 A의 입력 값 (5절의 예시와 같다). RFC는 줄을 나눠 적었는데, 여기서는 이어 붙였다
    static final String PLAINTEXT = "V2hlbiBJIGdyb3cgdXAsIEkgd2FudCB0byBiZSBhIHdhdGVybWVsb24";
    static final String AS_PUBLIC = "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    static final String AS_PRIVATE = "yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw";
    static final String UA_PUBLIC = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    static final String UA_PRIVATE = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94";
    static final String SALT = "DGv6ra1nlYgDCS1FRnbzlw";
    static final String AUTH_SECRET = "BTBZMqHH6r4Tts7J_aSIgg";

    // 부록 A의 결과: 머리 86바이트와 암호문. 5절의 본문은 이 둘을 이어 붙인 것이다
    static final String HEADER = "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    static final String CIPHERTEXT = "8pfeW0KbunFT06SuDKoJH9Ql87S1QUrdirN6GcG7sFz1y1sqLgVi1VhjVkHsUoEsbI_0LpXMuGvnzQ";
    static final String BODY = "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN";

    @Test
    void RFC_8291_예시와_같은_본문을_만든다(){
        // 예시 값을 바르게 옮겼는지 먼저 본다 (5절에 적힌 평문)
        assertThat(new String(decode(PLAINTEXT) , StandardCharsets.US_ASCII)).isEqualTo("When I grow up, I want to be a watermelon");
        KeyPair asKeys = new KeyPair(WebPushCrypto.publicKeyFromBytes(decode(AS_PUBLIC)) , WebPushCrypto.privateKeyFromBytes(decode(AS_PRIVATE)));

        byte[] body = WebPushCrypto.encrypt(decode(PLAINTEXT) , decode(UA_PUBLIC) , decode(AUTH_SECRET) , asKeys , decode(SALT));

        assertThat(WebPushCrypto.base64UrlEncode(body)).isEqualTo(BODY);
        assertThat(Arrays.copyOf(body , 86)).isEqualTo(decode(HEADER));
        assertThat(Arrays.copyOfRange(body , 86 , body.length)).isEqualTo(decode(CIPHERTEXT));
    }

    @Test
    void RFC_예시_본문을_브라우저_개인_키로_풀면_평문이_나온다() throws Exception{
        // 아래 decrypt가 RFC와 같은 규칙으로 푸는지 확인한다. 그래야 새 키로 만든 본문을 푸는 검사를 믿을 수 있다
        assertThat(decrypt(decode(BODY))).isEqualTo(decode(PLAINTEXT));
    }

    @Test
    void 새_키로_암호화한_본문은_길이가_맞고_브라우저_개인_키로_풀린다() throws Exception{
        byte[] plaintext = "{\"title\":\"새 댓글\",\"url\":\"/posts/1\"}".getBytes(StandardCharsets.UTF_8);

        byte[] body = WebPushCrypto.encrypt(plaintext , decode(UA_PUBLIC) , decode(AUTH_SECRET));

        // salt 16 + 덩어리 크기 4 + 키 길이 1 + 서버 공개 키 65 + 평문 + 끝 표시 1 + 검사 값 16
        assertThat(body).hasSize(16 + 4 + 1 + 65 + plaintext.length + 1 + 16);
        assertThat(decrypt(body)).isEqualTo(plaintext);

        // 보낼 때마다 salt와 서버 키를 새로 만들어서, 같은 평문이라도 본문이 달라진다
        byte[] again = WebPushCrypto.encrypt(plaintext , decode(UA_PUBLIC) , decode(AUTH_SECRET));
        assertThat(Arrays.copyOf(again , 16)).isNotEqualTo(Arrays.copyOf(body , 16));
        assertThat(Arrays.copyOfRange(again , 21 , 86)).isNotEqualTo(Arrays.copyOfRange(body , 21 , 86));
        assertThat(decrypt(again)).isEqualTo(plaintext);
    }

    @Test
    void 평문은_3993바이트까지_받아_본문이_4096바이트를_넘지_않는다() throws Exception{
        byte[] longest = new byte[3993];
        Arrays.fill(longest , (byte) 'a');

        byte[] body = WebPushCrypto.encrypt(longest , decode(UA_PUBLIC) , decode(AUTH_SECRET));

        assertThat(body).hasSize(4096);
        assertThat(decrypt(body)).isEqualTo(longest);
        assertThatThrownBy(() -> WebPushCrypto.encrypt(new byte[3994] , decode(UA_PUBLIC) , decode(AUTH_SECRET)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 길이나_모양이_틀린_브라우저_키와_auth는_받지_않는다(){
        byte[] plaintext = "hello".getBytes(StandardCharsets.US_ASCII);
        byte[] uaPublic = decode(UA_PUBLIC);
        byte[] auth = decode(AUTH_SECRET);

        // 64바이트 (맨 끝 한 바이트가 빠진 공개 키)
        assertThatThrownBy(() -> WebPushCrypto.encrypt(plaintext , Arrays.copyOf(uaPublic , 64) , auth))
                .isInstanceOf(IllegalArgumentException.class);
        // 65바이트지만 0x04로 시작하지 않는다
        byte[] notUncompressed = uaPublic.clone();
        notUncompressed[0] = 0x02;
        assertThatThrownBy(() -> WebPushCrypto.encrypt(plaintext , notUncompressed , auth))
                .isInstanceOf(IllegalArgumentException.class);
        // 모양은 맞지만 곡선 위의 점이 아니다 (Y 마지막 바이트를 바꿨다)
        byte[] offCurve = uaPublic.clone();
        offCurve[64] ^= 0x01;
        assertThatThrownBy(() -> WebPushCrypto.encrypt(plaintext , offCurve , auth))
                .isInstanceOf(IllegalArgumentException.class);
        // auth가 15바이트, 17바이트
        assertThatThrownBy(() -> WebPushCrypto.encrypt(plaintext , uaPublic , Arrays.copyOf(auth , 15)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WebPushCrypto.encrypt(plaintext , uaPublic , Arrays.copyOf(auth , 17)))
                .isInstanceOf(IllegalArgumentException.class);
        // 개인 키가 31바이트
        assertThatThrownBy(() -> WebPushCrypto.privateKeyFromBytes(Arrays.copyOf(decode(AS_PRIVATE) , 31)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 공개_키를_65바이트로_적었다가_되읽으면_같은_키다(){
        assertThat(WebPushCrypto.uncompressed(WebPushCrypto.publicKeyFromBytes(decode(UA_PUBLIC)))).isEqualTo(decode(UA_PUBLIC));
        // 좌표의 맨 앞 바이트가 0인 키(앞을 채워야 하는 키)는 128개에 하나꼴이라, 여러 개를 만들어 섞이게 한다
        for(int i = 0; i < 300; i++){
            ECPublicKey key = (ECPublicKey) WebPushCrypto.newKeyPair().getPublic();
            byte[] bytes = WebPushCrypto.uncompressed(key);
            assertThat(bytes).hasSize(65);
            assertThat(WebPushCrypto.publicKeyFromBytes(bytes).getW()).isEqualTo(key.getW());
        }
    }

    // 브라우저가 하는 일: 머리를 읽고, 브라우저 개인 키와 머리의 서버 공개 키로 같은 AES 키와 nonce를 구해 푼다 (RFC 8291 3.4절)
    // 암호화 코드의 계산을 부르지 않고 따로 적어서, 두 방향이 같은 규칙을 따르는지 본다
    private static byte[] decrypt(byte[] body) throws Exception{
        ByteBuffer buffer = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        buffer.get(salt);
        assertThat(buffer.getInt()).isEqualTo(4096);
        byte[] asPublic = new byte[buffer.get() & 0xFF];
        assertThat(asPublic).hasSize(65);
        buffer.get(asPublic);
        byte[] ciphertext = new byte[buffer.remaining()];
        buffer.get(ciphertext);

        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(WebPushCrypto.privateKeyFromBytes(decode(UA_PRIVATE)));
        agreement.doPhase(WebPushCrypto.publicKeyFromBytes(asPublic) , true);
        byte[] ecdhSecret = agreement.generateSecret();

        ByteArrayOutputStream keyInfo = new ByteArrayOutputStream();
        keyInfo.writeBytes("WebPush: info".getBytes(StandardCharsets.US_ASCII));
        keyInfo.write(0x00);
        keyInfo.writeBytes(decode(UA_PUBLIC));
        keyInfo.writeBytes(asPublic);
        keyInfo.write(0x01);
        byte[] ikm = hmac(hmac(decode(AUTH_SECRET) , ecdhSecret) , keyInfo.toByteArray());
        byte[] prk = hmac(salt , ikm);
        byte[] cek = Arrays.copyOf(hmac(prk , label("Content-Encoding: aes128gcm")) , 16);
        byte[] nonce = Arrays.copyOf(hmac(prk , label("Content-Encoding: nonce")) , 12);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE , new SecretKeySpec(cek , "AES") , new GCMParameterSpec(128 , nonce));
        byte[] padded = cipher.doFinal(ciphertext);
        // 끝 표시 0x02를 확인하고 뗀다
        assertThat(padded[padded.length - 1]).isEqualTo((byte) 0x02);
        return Arrays.copyOf(padded , padded.length - 1);
    }

    private static byte[] hmac(byte[] key , byte[] data) throws Exception{
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key , "HmacSHA256"));
        return mac.doFinal(data);
    }

    // 글자 + 0x00 + 0x01
    private static byte[] label(String text){
        byte[] ascii = text.getBytes(StandardCharsets.US_ASCII);
        byte[] bytes = Arrays.copyOf(ascii , ascii.length + 2);
        bytes[ascii.length + 1] = 0x01;
        return bytes;
    }

    static byte[] decode(String base64Url){
        return WebPushCrypto.base64UrlDecode(base64Url);
    }
}
