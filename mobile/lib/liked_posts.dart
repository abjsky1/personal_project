import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'api_client.dart';

// 이 휴대폰에서 좋아요를 누른 글 번호를 기억한다 (JM-127)
// 웹이 브라우저 저장소(localStorage)에 "liked:글번호"를 남기는 것과 같다. 서버는 누가 눌렀는지 모르므로,
// 같은 글을 또 누르지 못하게 하는 것은 휴대폰이 맡는다
// 기록은 휴대폰에만 있다. 아이폰은 앱을 지우면 기록도 지워져 다시 누를 수 있고 (웹에서 브라우저 기록을 지운 것과 같다),
// 안드로이드는 휴대폰의 자동 백업이 켜져 있으면 앱을 다시 설치할 때 기록도 돌아온다
// SharedPreferences: 휴대폰에 작은 값을 남겨 두는 플러터 팀의 패키지 (아이폰은 UserDefaults, 안드로이드는 SharedPreferences에 남는다)
class LikedPosts {
  // 지금 서버에 보내고 답을 기다리는 좋아요. 글 번호마다 그 답 (오른 뒤의 수, 오르지 않았으면 null)
  // 앱이 켜져 있는 동안만 기억한다. 답을 기다리는 사이에 화면을 나갔다가 같은 글을 다시 열면,
  // 새 화면은 이 답을 기다린 뒤에 누른 글인지 정한다 (휴대폰의 기록은 답이 온 뒤에 남으므로, 그전에 읽으면 두 번 보낼 수 있다)
  static final Map<int, Future<int?>> _sending = {};

  // 저장소의 열쇠 (웹과 같은 모양)
  static String _key(int postId) {
    return 'liked:$postId';
  }

  // 이 글의 좋아요를 보내는 중이면 그 답을 기다릴 수 있는 값 (오른 뒤의 수, 오르지 않았으면 null). 보내는 중이 아니면 null
  static Future<int?>? sending(int postId) {
    return _sending[postId];
  }

  // 전에 이 휴대폰에서 눌렀는지. 저장소를 읽지 못하면 누르지 않은 것으로 본다 (기억하지 못할 뿐 누를 수는 있다)
  static Future<bool> contains(int postId) async {
    try {
      final store = await SharedPreferences.getInstance();
      return store.getBool(_key(postId)) ?? false;
    } catch (error) {
      debugPrint('좋아요 기록을 읽지 못했다: $error');
      return false;
    }
  }

  // 좋아요를 서버에 보내고, 오르면 휴대폰에 남긴다. 서버가 센 수를 돌려준다
  // 오르지 않았으면 받은 오류를 그대로 던진다 (화면이 까닭을 알린다)
  static Future<int> send(ApiClient api, int postId) async {
    // Completer: 값을 나중에 넣어 주는 Future. 같은 글을 다시 연 화면이 answer.future로 답을 기다린다
    final answer = Completer<int?>();
    _sending[postId] = answer.future;
    try {
      // 1. 서버에 알리고 올린 뒤의 수를 받는다
      final count = await api.like(postId);
      // 2. 다시 열어도 눌린 모양이게 휴대폰에 남긴다
      await _add(postId);
      answer.complete(count);
      return count;
    } catch (error) {
      // 3. 오르지 않았다. 기다리던 화면은 다시 누를 수 있게 된다
      answer.complete(null);
      rethrow;
    } finally {
      // finally: 오르든 아니든 마지막에 한다. 휴대폰에 남긴 뒤에 지우므로, 그 뒤에 연 화면은 기록을 읽으면 된다
      _sending.remove(postId);
    }
  }

  // 눌렀다고 남긴다. 남기지 못해도 서버의 좋아요는 이미 올랐으므로 넘어간다 (다음에 열면 다시 누를 수 있을 뿐이다)
  static Future<void> _add(int postId) async {
    try {
      final store = await SharedPreferences.getInstance();
      await store.setBool(_key(postId), true);
    } catch (error) {
      debugPrint('좋아요 기록을 남기지 못했다: $error');
    }
  }

  // 좋아요 수 둘 가운데 큰 쪽 (모르는 수는 null). 좋아요는 취소가 없어서 수가 줄지 않으므로,
  // 늦게 도착한 답이 더 작은 수를 가져와도 화면의 수를 줄이지 않는다
  static int? largerCount(int? a, int? b) {
    if (a == null) {
      return b;
    } else if (b == null) {
      return a;
    } else if (a > b) {
      return a;
    } else {
      return b;
    }
  }

  // 테스트마다 보내는 중인 좋아요를 비운다 (앞 테스트가 답을 기다리다 끝났어도 다음 테스트에 남지 않게)
  @visibleForTesting
  static void forgetSending() {
    _sending.clear();
  }
}
