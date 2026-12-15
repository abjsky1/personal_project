package backend.push;

import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

// 푸시 서비스에 "이 알림은 이 서버가 보냈다"고 밝히는 Authorization 머리 값을 만든다 (RFC 8292, VAPID)
//
// 서버는 VAPID 키 쌍(P-256) 하나를 계속 쓴다. 브라우저가 구독할 때 이 공개 키를 applicationServerKey로 넘기면,
// 푸시 서비스는 그 구독으로 오는 알림이 같은 키로 서명됐는지 확인한다
// 머리 값 = "vapid t=<JWT>, k=<공개 키>". JWT는 ES256(P-256 + SHA-256)으로 서명하고, 받는 곳(aud), 만료 시각(exp), 연락처(sub)를 담는다
public final class VapidSigner {

    // JWT 유효 시간. RFC 8292는 24시간을 넘지 말라고 해서 그 절반으로 둔다
    static final Duration TOKEN_LIFETIME = Duration.ofHours(12);
    // ES256 서명 길이: R 32바이트 + S 32바이트 (RFC 7518 3.4절)
    static final int SIGNATURE_LENGTH = 64;
    // JWT 머리. 늘 같아서 base64url로 한 번만 바꿔 둔다
    private static final String JWT_HEADER = WebPushCrypto.base64UrlEncode("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));

    private final ECPublicKey publicKey;
    private final ECPrivateKey privateKey;
    // 머리 값의 k= 에 그대로 넣는 공개 키 (끝의 = 없는 base64url)
    private final String publicKeyText;
    private final String subject;

    // publicKey: 압축하지 않은 점 65바이트, privateKey: 정수 d 32바이트. 둘 다 base64url 글자
    // subject: 푸시 서비스가 문제가 있을 때 연락할 곳 (mailto: 또는 https: 로 시작)
    public VapidSigner(String publicKey , String privateKey , String subject){
        byte[] publicBytes = WebPushCrypto.base64UrlDecode(publicKey);
        this.publicKey = WebPushCrypto.publicKeyFromBytes(publicBytes);
        this.privateKey = WebPushCrypto.privateKeyFromBytes(WebPushCrypto.base64UrlDecode(privateKey));
        this.publicKeyText = WebPushCrypto.base64UrlEncode(publicBytes);
        this.subject = checkedSubject(subject);
        // 두 키가 한 쌍인지 확인한다. 자바에는 개인 키에서 공개 키를 바로 구하는 기능이 없어서,
        // 정해진 글을 개인 키로 서명하고 공개 키로 검증해 본다.
        // 짝이 맞지 않으면 푸시 서비스가 모든 알림을 거절하므로, 서버가 뜰 때 바로 알 수 있게 한다
        byte[] probe = "VAPID key pair check".getBytes(StandardCharsets.US_ASCII);
        if(!verifies(probe , sign(probe))){
            throw new IllegalArgumentException("VAPID 개인 키와 공개 키가 한 쌍이 아닙니다");
        }
    }

    // endpoint(구독 주소)로 알림을 보낼 때 쓰는 Authorization 머리 값
    public String authorization(String endpoint , Instant now){
        long expiresAt = now.plus(TOKEN_LIFETIME).getEpochSecond();
        String claims = "{\"aud\":\"" + audience(endpoint) + "\",\"exp\":" + expiresAt + ",\"sub\":\"" + subject + "\"}";
        String signingInput = JWT_HEADER + "." + WebPushCrypto.base64UrlEncode(claims.getBytes(StandardCharsets.UTF_8));
        byte[] signature = derToRaw(sign(signingInput.getBytes(StandardCharsets.US_ASCII)));
        return "vapid t=" + signingInput + "." + WebPushCrypto.base64UrlEncode(signature) + ", k=" + publicKeyText;
    }

    // aud: 구독 주소의 scheme://host 에 포트가 적혀 있으면 :포트 까지. 푸시 서비스는 이 값이 자기 주소인지 본다
    // 구독 주소는 사용자마다 다른, 밖에 알리지 않는 값이라 오류 글에 넣지 않는다
    static String audience(String endpoint){
        URI uri = URI.create(endpoint);
        if(uri.getScheme() == null || uri.getHost() == null){
            throw new IllegalArgumentException("구독 주소에 scheme이나 host가 없습니다");
        }
        String origin = uri.getScheme() + "://" + uri.getHost();
        if(uri.getPort() != -1){
            origin += ":" + uri.getPort();
        }
        return origin;
    }

    // 자바의 SHA256withECDSA는 서명을 DER 모양(SEQUENCE 안에 정수 R과 S)으로 준다.
    // JWT는 R 32바이트 + S 32바이트를 그대로 이어 붙인 64바이트를 쓰므로 바꾼다 (RFC 7518 3.4절)
    // DER = 0x30 전체 길이, 0x02 R 길이 R, 0x02 S 길이 S
    // DER 정수는 맨 앞 비트가 1이면 앞에 0x00을 붙여 33바이트가 되고, 값이 작으면 32바이트보다 짧다. 둘 다 32바이트로 맞춘다
    static byte[] derToRaw(byte[] der){
        // P-256 서명은 길어야 72바이트라, 전체 길이는 늘 한 바이트로 적힌다
        if(der.length < 8 || der[0] != 0x30 || (der[1] & 0xFF) != der.length - 2){
            throw new IllegalArgumentException("ECDSA DER 서명의 모양이 아닙니다");
        }
        byte[] raw = new byte[SIGNATURE_LENGTH];
        int next = copyInteger(der , 2 , raw , 0);
        next = copyInteger(der , next , raw , SIGNATURE_LENGTH / 2);
        if(next != der.length){
            throw new IllegalArgumentException("ECDSA DER 서명 뒤에 남는 바이트가 있습니다");
        }
        return raw;
    }

    // der의 pos에 있는 정수(0x02 길이 값)를 raw의 offset부터 32바이트로 옮기고, 정수가 끝난 다음 자리를 돌려준다
    private static int copyInteger(byte[] der , int pos , byte[] raw , int offset){
        if(pos + 2 > der.length || der[pos] != 0x02){
            throw new IllegalArgumentException("ECDSA DER 서명의 정수 자리가 아닙니다");
        }
        int start = pos + 2;
        int end = start + (der[pos + 1] & 0xFF);
        if(end > der.length){
            throw new IllegalArgumentException("ECDSA DER 서명의 정수가 잘렸습니다");
        }
        // 앞의 0 바이트를 떼고 32바이트에 맞춰 뒤쪽에 채운다 (32바이트를 넘는 값이면 toFixedLength가 거절한다)
        byte[] fixed = WebPushCrypto.toFixedLength(new BigInteger(1 , Arrays.copyOfRange(der , start , end)) , SIGNATURE_LENGTH / 2);
        System.arraycopy(fixed , 0 , raw , offset , fixed.length);
        return end;
    }

    // sub는 JSON 글자 안에 그대로 넣으므로, 따옴표와 역슬래시와 제어 문자가 없어야 한다
    private static String checkedSubject(String subject){
        if(subject == null || !(subject.startsWith("mailto:") || subject.startsWith("https:"))){
            throw new IllegalArgumentException("VAPID subject는 mailto: 또는 https: 로 시작해야 합니다");
        }
        for(char c : subject.toCharArray()){
            if(c == '"' || c == '\\' || c < 0x20){
                throw new IllegalArgumentException("VAPID subject에 쓸 수 없는 글자가 있습니다");
            }
        }
        return subject;
    }

    private byte[] sign(byte[] data){
        try{
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(privateKey);
            signer.update(data);
            return signer.sign();
        }catch(GeneralSecurityException e){
            // SHA256withECDSA는 모든 자바에 들어 있고 키도 생성자에서 확인해서, 실제로는 일어나지 않는다
            throw new IllegalStateException(e);
        }
    }

    private boolean verifies(byte[] data , byte[] der){
        try{
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(publicKey);
            verifier.update(data);
            return verifier.verify(der);
        }catch(GeneralSecurityException e){
            throw new IllegalStateException(e);
        }
    }
}
