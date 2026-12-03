import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/api_config.dart';

//  [서버 주소 확인 테스트] 출시 빌드는 https만, 주소 모양이 틀리면 시작하지 않는다 (JM-90, 기획서 19.6절)
//  [새 문법] group, test, expect : 테스트 묶음, 테스트 하나, "이 값이어야 한다" (자바의 JUnit과 같은 일)
void main() {
  test('끝의 / 를 떼고 돌려준다', () {
    expect(
      checkBaseUrl('https://jjikmuk.com/', release: true),
      'https://jjikmuk.com',
    );
    expect(
      checkBaseUrl(' http://localhost:8080 ', release: false),
      'http://localhost:8080',
    );
  });

  test('개발 빌드는 http 주소를 쓸 수 있다 (시뮬레이터와 에뮬레이터의 로컬 서버)', () {
    expect(
      checkBaseUrl('http://10.0.2.2:8080', release: false),
      'http://10.0.2.2:8080',
    );
  });

  test('출시 빌드에 http 주소를 넣으면 시작하지 않는다', () {
    //  [새 문법] throwsStateError : 이 함수를 부르면 StateError가 나야 한다는 뜻
    expect(
      () => checkBaseUrl('http://jjikmuk.com', release: true),
      throwsStateError,
    );
  });

  test('주소 모양이 틀리면 시작하지 않는다', () {
    expect(
      () => checkBaseUrl('jjikmuk.com', release: false),
      throwsArgumentError,
    );
    expect(
      () => checkBaseUrl('https://jjikmuk.com/api', release: false),
      throwsArgumentError,
    );
    expect(
      () => checkBaseUrl('ftp://jjikmuk.com', release: false),
      throwsArgumentError,
    );
    expect(() => checkBaseUrl('', release: false), throwsArgumentError);
    expect(
      () => checkBaseUrl('https://jjikmuk.com#x', release: false),
      throwsArgumentError,
    );
    expect(
      () => checkBaseUrl('https://user@jjikmuk.com', release: false),
      throwsArgumentError,
    );
    expect(
      () => checkBaseUrl('https://jjikmuk.com?a=1', release: false),
      throwsArgumentError,
    );
  });

  test('주소를 주지 않으면 실제 서버 (테스트는 --dart-define 없이 돈다)', () {
    expect(ApiConfig.baseUrl(), 'https://jjikmuk.com');
  });
}
