package backend.image;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

// 테스트용 사진 저장소: 저장, 꺼내기, 지우기는 감싼 진짜 저장소에 맡기고, "사진을 저장하기 직전에 할 일"만 끼워 넣는다 (JM-136)
// 사진을 저장하는 사이에 다른 요청이 끼어든 것처럼 만들 때 쓴다 (PostUploadKeyRaceTest)
//
// Mockito 스파이에 doAnswer(...).when(스파이).saveJpeg(any())로 심지 않는 까닭 (PR #129의 CI에서 한 번 실패했다):
// - 이 빈은 뒤에서 도는 분석 일꾼(@Async)도 같이 쓴다. 일꾼은 글을 맡은 뒤 이 저장소에서 사진을 꺼낸다(load)
// - when(스파이)는 심을 동작을 스파이에 올려 두고, 바로 다음에 그 스파이에서 불린 메서드가 그것을 가져가 자기 동작으로 삼는다.
//   어느 스레드가 부른 메서드인지는 보지 않는다. 그 짧은 사이에 일꾼이 load를 부르면 일꾼의 load가 동작을 가져가고,
//   테스트 쪽 saveJpeg(any())는 심기를 끝내지 못했다며 실패한다 (UnfinishedStubbingException)
// - 여기서는 할 일을 AtomicReference에 한 번에 넣는다. "넣는 중"인 때가 없어서 일꾼이 언제 불러도 겹치지 않는다
public class SaveHookImageStorage implements ImageStorage {

    private final ImageStorage real;

    // 사진을 저장하기 직전에 부를 일. null이면 그냥 저장한다
    // AtomicReference: 테스트 스레드가 넣은 값을 요청 스레드가 바로 본다 (분석 일꾼은 load만 불러 이 값을 읽지 않는다)
    private final AtomicReference<Runnable> beforeSave = new AtomicReference<>();

    public SaveHookImageStorage(ImageStorage real){
        this.real = real;
    }

    // 지금부터 사진을 저장할 때마다 저장하기 직전에 hook을 부른다. null을 넣으면 끼워 넣은 일을 뺀다
    public void beforeSave(Runnable hook){
        beforeSave.set(hook);
    }

    @Override
    public String saveJpeg(byte[] jpeg){
        Runnable hook = beforeSave.get();
        if(hook != null){
            hook.run();
        }
        return real.saveJpeg(jpeg);
    }

    @Override
    public Optional<byte[]> load(String key){
        return real.load(key);
    }

    @Override
    public void delete(String key){
        real.delete(key);
    }
}
