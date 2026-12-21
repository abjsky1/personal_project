package backend.image;

import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

// 올린 사진을 AWS S3에 저장한다. (배포 서버용)
// S3: AWS의 파일 보관 서비스. 서버(EC2)와 따로 있어서, 서버를 지우거나 새로 만들어도 사진이 남는다.
//
// app.image-storage=s3 일 때만 이 클래스가 쓰인다. (내 PC에서는 LocalImageStorage)
// 버킷(S3의 저장 공간 하나)은 공개하지 않는다. 사진은 브라우저가 S3에서 직접 받지 않고, ImageController를 거쳐서 받는다.
// → 버킷을 외부에 열어 둘 필요가 없고, 사진 주소도 지금처럼 /images/파일이름 으로 그대로 쓴다.
//
// DisposableBean: 서버가 꺼질 때 destroy()를 불러 준다 → S3 연결을 정리한다.
@Slf4j
@Component
@ConditionalOnProperty(name = "app.image-storage" , havingValue = "s3")
public class S3ImageStorage implements ImageStorage, DisposableBean {

    // 버킷 안에서 사진을 모아 두는 폴더 이름 (S3에는 진짜 폴더가 없고, 이름 앞부분으로 구분한다)
    private static final String PREFIX = "images/";

    private final S3Client s3;
    private final String bucket;

    // 버킷 이름과 지역(예: ap-northeast-2 = 서울)은 설정에서 받는다.
    // @Autowired: 생성자가 둘이라, Spring이 쓸 것을 표시한다
    @Autowired
    public S3ImageStorage(@Value("${app.s3.bucket}") String bucket , @Value("${app.s3.region}") String region){
        // S3Client: S3와 통신하는 도구
        // 접근 권한(자격 증명)은 코드나 설정 파일에 적지 않는다.
        // EC2 서버에 붙여 둔 IAM 역할(권한 묶음)을 AWS SDK가 자동으로 찾아서 쓴다. → 비밀 키가 어디에도 남지 않는다.
        this(S3Client.builder().region(Region.of(region)).build() , bucket);
        log.info("Image storage: S3 bucket={}, region={}" , bucket , region);
    }

    // 가짜 S3에 연결한 S3Client를 넣어 보는 테스트도 이 생성자를 쓴다 (S3ImageStorageTest)
    S3ImageStorage(S3Client s3 , String bucket){
        this.s3 = s3;
        this.bucket = bucket;
    }

    @Override
    public String saveJpeg(byte[] jpeg){
        String key = UUID.randomUUID() + ".jpg";
        // putObject: S3에 파일 하나를 올린다. contentType을 적어 두면 S3에서도 JPEG로 알아본다.
        s3.putObject(
                PutObjectRequest.builder().bucket(bucket).key(PREFIX + key).contentType("image/jpeg").build() ,
                RequestBody.fromBytes(jpeg));
        return key;
    }

    @Override
    public Optional<byte[]> load(String key){
        try{
            // getObjectAsBytes: S3에서 파일 하나를 통째로 받아 온다. (사진 하나가 수백 KB라 메모리로 받아도 괜찮다)
            byte[] bytes = s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(PREFIX + key).build())
                    .asByteArray();
            return Optional.of(bytes);
        }catch(NoSuchKeyException e){
            // 그런 파일이 없음 → 404로 응답하게 비어 있는 결과를 돌려준다.
            return Optional.empty();
        }catch(S3Exception e){
            // NoSuchKeyException도 S3Exception의 한 종류라 위에서 먼저 잡는다. 여기는 그 밖의 S3 오류
            if(!isMissingAnsweredAs403(e)){
                throw e;
            }
            // 진짜 없는 사진인지 나중에 볼 수 있게 S3의 요청 번호를 남긴다 (S3의 접근 기록에서 이 번호로 찾는다)
            log.warn("Photo treated as missing, S3 answered 403: requestId={}" , e.requestId());
            return Optional.empty();
        }
    }

    // S3가 "없는 파일"을 403으로 답한 것인지 (JM-101)
    // 역할에 목록 권한(s3:ListBucket)이 있으면 S3는 없는 파일에 404(NoSuchKey)로, 없으면 403(AccessDenied)으로 답한다
    // → 역할의 권한이 어느 쪽이어도 없는 사진은 없는 사진으로 다룬다.
    //
    // 403을 모두 없는 사진으로 보지는 않는다: 읽기 권한이나 암호화 키(KMS)가 막힌 고장까지 404가 되면
    // 사이트의 사진이 모두 사라져도 에러 경보가 울리지 않고, 뒤에서 도는 일꾼(태그 채우기)은 기다리는 대신 세 번뿐인 기회를 쓴다.
    // 그래서 S3가 적어 준 까닭이 목록 권한일 때와 까닭이 아예 없을 때만 없는 사진으로 보고,
    // 다른 까닭(s3:GetObject나 kms:Decrypt가 막힘, 암호화 키가 없음 등)이 적혀 있으면 고장으로 보고 그대로 던진다
    private static boolean isMissingAnsweredAs403(S3Exception e){
        AwsErrorDetails details = e.awsErrorDetails();
        // 403에는 서버 시계 어긋남(RequestTimeTooSkewed) 같은 것도 있다 → 오류 이름이 AccessDenied인 것만
        if(e.statusCode() != 403 || details == null || !"AccessDenied".equals(details.errorCode())){
            return false;
        }
        // 까닭이 적힌 모양: "User: ... is not authorized to perform: s3:ListBucket on resource: ... because ..."
        // 까닭이 없는 모양: "Access Denied"
        String message = details.errorMessage();
        return message == null || message.equals("Access Denied") || message.contains("s3:ListBucket");
    }

    // S3에서 파일 하나를 지운다 (JM-132, 보관함의 완전 삭제). 없는 파일을 지워도 S3는 성공으로 답한다 → 다시 눌러도 된다.
    // 서버 역할(macros-ec2)에 s3:DeleteObject 권한이 있어야 한다. 없으면 S3Exception(403)이 나고, 부른 쪽이 완전 삭제를 멈춘다.
    // 버킷의 버전 관리가 켜져 있으면 "지웠다는 표시"만 생기고 옛 버전은 남는다 (기획서 10절)
    @Override
    public void delete(String key){
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(PREFIX + key).build());
    }

    @Override
    public void destroy(){
        s3.close();
    }
}
