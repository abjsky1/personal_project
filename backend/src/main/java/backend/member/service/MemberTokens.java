package backend.member.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

// 쿠키에 넣는 무작위 값과 그 해시를 만드는 도구
public final class MemberTokens {

    private static final SecureRandom RANDOM = new SecureRandom();
    // 무작위 값의 바이트 수. 16진수로 적으면 글자 수는 두 배(64)
    private static final int TOKEN_BYTES = 32;

    private MemberTokens(){
    }

    public static String newToken(){
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    // 우리가 만든 값의 모양인지. 아니면 DB를 찾아보지 않는다
    public static boolean isToken(String value){
        return value != null && value.matches("[0-9a-f]{64}");
    }

    // 000000 ~ 999999
    public static String newCode(){
        return String.format("%06d" , RANDOM.nextInt(1_000_000));
    }

    public static String sha256(String text){
        try{
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        }catch(NoSuchAlgorithmException e){
            // SHA-256은 모든 자바에 들어 있어서 실제로는 일어나지 않는다
            throw new IllegalStateException(e);
        }
    }

    // 비밀값은 끝까지 비교한다 (걸린 시간으로 몇 글자까지 맞았는지 짐작하지 못하게)
    public static boolean same(String given , String expected){
        return given != null && expected != null
                && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8) , expected.getBytes(StandardCharsets.UTF_8));
    }
}
