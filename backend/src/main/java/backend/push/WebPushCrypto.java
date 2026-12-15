package backend.push;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.EllipticCurve;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

// 웹 푸시 알림의 본문을 구독한 브라우저만 풀 수 있게 암호화한다 (RFC 8291, 내용 암호화 방식 aes128gcm)
//
// 브라우저가 구독할 때 주는 값 두 개를 쓴다
// p256dh: 브라우저의 P-256 공개 키 65바이트 (ua_public), auth: 브라우저가 만든 비밀 값 16바이트 (auth_secret)
// 보낼 때마다 서버도 새 P-256 키 쌍과 salt 16바이트를 만든다. 서버 개인 키와 브라우저 공개 키로 ECDH 공유 비밀을 구하고,
// 여기에 auth와 salt를 HMAC-SHA-256으로 섞어 AES 키(CEK)와 nonce를 만든다.
// 브라우저는 자기 개인 키와, 본문 머리에 적힌 서버 공개 키로 같은 값을 구해 푼다
//
// 본문 = 머리 86바이트(salt 16 + 덩어리 크기 4 + 키 길이 1 + 서버 공개 키 65) + 암호문 덩어리 하나 (RFC 8188)
public final class WebPushCrypto {

    // 공개 키 길이: 0x04 + X 32바이트 + Y 32바이트 (압축하지 않은 점)
    static final int PUBLIC_KEY_LENGTH = 65;
    // P-256 좌표 하나와 개인 키(정수 d)의 길이
    static final int COORDINATE_LENGTH = 32;
    static final int AUTH_SECRET_LENGTH = 16;
    static final int SALT_LENGTH = 16;
    // 머리에 적는 덩어리(record) 크기. 알림은 덩어리 하나로 보내므로, 평문 + 끝 표시 + 검사 값보다 크기만 하면 된다
    static final int RECORD_SIZE = 4096;
    // 머리 86바이트 = salt 16 + 덩어리 크기 4 + 키 길이 1 + 서버 공개 키 65
    static final int HEADER_LENGTH = SALT_LENGTH + 4 + 1 + PUBLIC_KEY_LENGTH;
    // AES-GCM이 암호문 뒤에 붙이는 검사 값(tag)
    static final int TAG_LENGTH = 16;
    // 평문 뒤에 붙이는 끝 표시. 0x02는 "마지막 덩어리이고 뒤에 채움 바이트가 없다"는 뜻이다
    static final byte LAST_RECORD = 0x02;
    // 푸시 서비스는 본문을 4,096바이트까지만 받아 주면 된다 (RFC 8030 7.2절)
    static final int MAX_BODY_LENGTH = 4096;
    // 평문 최대 3,993바이트 = 본문 4096 - 머리 86 - 검사 값 16 - 끝 표시 1 (RFC 8291 4절의 계산과 같다)
    static final int MAX_PLAINTEXT_LENGTH = MAX_BODY_LENGTH - HEADER_LENGTH - TAG_LENGTH - 1;

    private static final String CURVE = "secp256r1";
    private static final ECParameterSpec P256 = p256();
    private static final SecureRandom RANDOM = new SecureRandom();

    private WebPushCrypto(){
    }

    // 알림 본문(평문)을 암호화해 푸시 서비스에 보낼 본문을 만든다. 보낼 때마다 서버 키 쌍과 salt를 새로 만든다
    public static byte[] encrypt(byte[] plaintext , byte[] uaPublic , byte[] authSecret){
        byte[] salt = new byte[SALT_LENGTH];
        RANDOM.nextBytes(salt);
        return encrypt(plaintext , uaPublic , authSecret , newKeyPair() , salt);
    }

    // 서버 키 쌍과 salt를 밖에서 받는 쪽. RFC 예시 값으로 결과를 바이트까지 맞춰 보는 테스트가 쓴다
    static byte[] encrypt(byte[] plaintext , byte[] uaPublic , byte[] authSecret , KeyPair asKeys , byte[] salt){
        if(plaintext.length > MAX_PLAINTEXT_LENGTH){
            throw new IllegalArgumentException("알림 본문이 너무 깁니다: " + plaintext.length + "바이트 (최대 " + MAX_PLAINTEXT_LENGTH + "바이트)");
        }
        if(authSecret == null || authSecret.length != AUTH_SECRET_LENGTH){
            throw new IllegalArgumentException("구독의 auth 값은 16바이트여야 합니다");
        }
        if(salt.length != SALT_LENGTH){
            throw new IllegalArgumentException("salt는 16바이트여야 합니다");
        }
        // 브라우저 공개 키의 길이와 모양, 곡선 위의 점인지를 여기서 확인한다
        ECPublicKey uaKey = publicKeyFromBytes(uaPublic);
        byte[] asPublic = uncompressed((ECPublicKey) asKeys.getPublic());
        try{
            // 1. ECDH: 서버 개인 키와 브라우저 공개 키로 공유 비밀 32바이트를 구한다
            KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
            agreement.init(asKeys.getPrivate());
            agreement.doPhase(uaKey , true);
            byte[] ecdhSecret = agreement.generateSecret();

            // 2. auth를 섞는다. key_info에 두 공개 키를 넣어, 이 브라우저와 이 서버 키 사이에서만 나오는 값으로 만든다
            byte[] prkKey = hmac(authSecret , ecdhSecret);
            byte[] keyInfo = concat(ascii("WebPush: info") , new byte[] {0x00} , uaPublic , asPublic , new byte[] {0x01});
            byte[] ikm = hmac(prkKey , keyInfo);

            // 3. salt를 섞어 이번 알림에만 쓰는 PRK를 만들고, 거기서 AES 키 16바이트와 nonce 12바이트를 뽑는다
            byte[] prk = hmac(salt , ikm);
            byte[] cek = Arrays.copyOf(hmac(prk , info("Content-Encoding: aes128gcm")) , 16);
            byte[] nonce = Arrays.copyOf(hmac(prk , info("Content-Encoding: nonce")) , 12);

            // 4. 평문 뒤에 끝 표시를 붙여 AES-128-GCM으로 암호화한다
            // 덩어리가 하나뿐이라 nonce를 그대로 쓴다 (덩어리 순번 0과 XOR한 값과 같다)
            byte[] padded = Arrays.copyOf(plaintext , plaintext.length + 1);
            padded[plaintext.length] = LAST_RECORD;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE , new SecretKeySpec(cek , "AES") , new GCMParameterSpec(TAG_LENGTH * 8 , nonce));
            byte[] ciphertext = cipher.doFinal(padded);

            // 5. 머리(salt, 덩어리 크기, 서버 공개 키) 뒤에 암호문을 붙인다. 숫자는 큰 자리부터 적는다 (ByteBuffer의 기본)
            ByteBuffer body = ByteBuffer.allocate(HEADER_LENGTH + ciphertext.length);
            body.put(salt);
            body.putInt(RECORD_SIZE);
            body.put((byte) PUBLIC_KEY_LENGTH);
            body.put(asPublic);
            body.put(ciphertext);
            return body.array();
        }catch(GeneralSecurityException e){
            // ECDH, HMAC-SHA-256, AES-GCM은 모든 자바에 들어 있고 키도 위에서 확인해서, 실제로는 일어나지 않는다
            throw new IllegalStateException(e);
        }
    }

    // 압축하지 않은 점 65바이트(0x04 + X + Y)를 자바의 공개 키로 바꾼다
    // 곡선 위에 없는 점도 여기서 거절한다. 잘못 저장된 구독 값이 암호화 도중에 알아보기 힘든 오류를 내지 않게 미리 막는다
    public static ECPublicKey publicKeyFromBytes(byte[] point){
        if(point == null || point.length != PUBLIC_KEY_LENGTH || point[0] != 0x04){
            throw new IllegalArgumentException("P-256 공개 키는 0x04로 시작하는 65바이트여야 합니다");
        }
        BigInteger x = new BigInteger(1 , Arrays.copyOfRange(point , 1 , 1 + COORDINATE_LENGTH));
        BigInteger y = new BigInteger(1 , Arrays.copyOfRange(point , 1 + COORDINATE_LENGTH , PUBLIC_KEY_LENGTH));
        if(!onCurve(x , y)){
            throw new IllegalArgumentException("P-256 곡선 위의 점이 아닙니다");
        }
        try{
            return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x , y) , P256));
        }catch(GeneralSecurityException e){
            throw new IllegalStateException(e);
        }
    }

    // 개인 키(정수 d) 32바이트를 자바의 개인 키로 바꾼다. d는 1 이상, 곡선의 위수(order) 미만이어야 한다
    public static ECPrivateKey privateKeyFromBytes(byte[] scalar){
        if(scalar == null || scalar.length != COORDINATE_LENGTH){
            throw new IllegalArgumentException("P-256 개인 키는 32바이트여야 합니다");
        }
        BigInteger d = new BigInteger(1 , scalar);
        if(d.signum() == 0 || d.compareTo(P256.getOrder()) >= 0){
            throw new IllegalArgumentException("P-256 개인 키의 범위를 벗어났습니다");
        }
        try{
            return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(d , P256));
        }catch(GeneralSecurityException e){
            throw new IllegalStateException(e);
        }
    }

    // 자바의 공개 키를 압축하지 않은 점 65바이트(0x04 + X 32바이트 + Y 32바이트)로 적는다
    public static byte[] uncompressed(ECPublicKey key){
        ECPoint point = key.getW();
        byte[] bytes = new byte[PUBLIC_KEY_LENGTH];
        bytes[0] = 0x04;
        System.arraycopy(toFixedLength(point.getAffineX() , COORDINATE_LENGTH) , 0 , bytes , 1 , COORDINATE_LENGTH);
        System.arraycopy(toFixedLength(point.getAffineY() , COORDINATE_LENGTH) , 0 , bytes , 1 + COORDINATE_LENGTH , COORDINATE_LENGTH);
        return bytes;
    }

    // base64url 글자를 바이트로 바꾼다. 브라우저는 끝의 = 없이 주지만, = 가 붙어 와도 읽는다
    public static byte[] base64UrlDecode(String text){
        return Base64.getUrlDecoder().decode(text);
    }

    // 바이트를 끝의 = 없는 base64url 글자로 바꾼다 (JWT와 VAPID 키가 쓰는 모양)
    public static String base64UrlEncode(byte[] bytes){
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // 0 이상의 정수를 앞을 0으로 채운 length바이트로 적는다
    // BigInteger.toByteArray()는 맨 앞 비트가 1이면 부호용 0x00을 앞에 붙이고(33바이트), 값이 작으면 32바이트보다 짧게 준다
    static byte[] toFixedLength(BigInteger value , int length){
        if(value.signum() < 0 || value.bitLength() > length * 8){
            throw new IllegalArgumentException(length + "바이트에 들어가지 않는 값입니다");
        }
        byte[] bytes = value.toByteArray();
        byte[] fixed = new byte[length];
        // 뒤에서부터 length바이트까지만 옮긴다. 넘치는 앞 바이트는 부호용 0x00이다
        int copied = Math.min(bytes.length , length);
        System.arraycopy(bytes , bytes.length - copied , fixed , length - copied , copied);
        return fixed;
    }

    // 알림마다 새로 만드는 서버 키 쌍 (P-256)
    static KeyPair newKeyPair(){
        try{
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec(CURVE) , RANDOM);
            return generator.generateKeyPair();
        }catch(GeneralSecurityException e){
            throw new IllegalStateException(e);
        }
    }

    // y^2 = x^3 + ax + b (mod p) 를 만족하는지 본다. 좌표는 p보다 작아야 한다
    private static boolean onCurve(BigInteger x , BigInteger y){
        EllipticCurve curve = P256.getCurve();
        BigInteger p = ((ECFieldFp) curve.getField()).getP();
        if(x.compareTo(p) >= 0 || y.compareTo(p) >= 0){
            return false;
        }
        BigInteger left = y.multiply(y).mod(p);
        BigInteger right = x.pow(3).add(curve.getA().multiply(x)).add(curve.getB()).mod(p);
        return left.equals(right);
    }

    // P-256 곡선의 값(p, a, b, 기준점, 위수). 자바에 들어 있는 secp256r1을 이름으로 꺼낸다
    private static ECParameterSpec p256(){
        try{
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec(CURVE));
            return parameters.getParameterSpec(ECParameterSpec.class);
        }catch(GeneralSecurityException e){
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key , byte[] data) throws GeneralSecurityException{
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key , "HmacSHA256"));
        return mac.doFinal(data);
    }

    // CEK와 nonce를 뽑을 때 쓰는 이름표: 글자 + 0x00 + 0x01 (HKDF-Expand의 첫 블록)
    private static byte[] info(String label){
        return concat(ascii(label) , new byte[] {0x00, 0x01});
    }

    private static byte[] ascii(String text){
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] concat(byte[]... parts){
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for(byte[] part : parts){
            out.writeBytes(part);
        }
        return out.toByteArray();
    }
}
