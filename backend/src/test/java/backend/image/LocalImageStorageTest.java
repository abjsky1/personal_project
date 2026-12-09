package backend.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 내 PC 폴더 저장소의 사진 지우기 (JM-132, 보관함의 완전 삭제): 지우고, 이미 없는 파일은 그냥 넘어가고, 폴더 밖은 지우지 않는다
// Spring 없이 저장소 객체만 만들어 본다. @TempDir: 테스트마다 JUnit이 빈 임시 폴더를 만들고 끝나면 지운다
class LocalImageStorageTest {

    @TempDir
    Path folder;

    @Test
    void 사진을_지우면_다시_읽을_수_없고_없는_사진을_다시_지워도_괜찮다() throws Exception{
        LocalImageStorage storage = new LocalImageStorage(folder.toString());
        String key = storage.saveJpeg(new byte[] {1 , 2 , 3});
        assertThat(storage.load(key)).isPresent();

        storage.delete(key);

        assertThat(storage.load(key)).isEmpty();
        // 이미 없는 파일을 지워도 예외가 나지 않는다 → 완전 삭제를 다시 눌러도 된다
        storage.delete(key);
    }

    @Test
    void 사진_폴더_밖을_가리키는_이름은_지우지_않는다() throws Exception{
        Path outside = Files.writeString(folder.resolve("outside.txt") , "keep");
        LocalImageStorage storage = new LocalImageStorage(folder.resolve("uploads").toString());

        assertThatThrownBy(() -> storage.delete("../outside.txt")).isInstanceOf(IllegalArgumentException.class);
        assertThat(outside).exists();
    }
}
