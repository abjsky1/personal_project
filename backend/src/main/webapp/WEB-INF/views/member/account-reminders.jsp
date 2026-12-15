<%-- 계정의 끼니 알림 (JM-120, 기획서 20.8, 20.10의 10): 끼니 시각과 켜고 끄기, 잠금 화면에 숫자 숨기기, 이 기기에서 알림 받기 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>끼니 알림 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/me/account">← 마이페이지</a>
		<h1>끼니 알림</h1>
	</header>

	<div class="narrow member-page">
		<c:if test="${not empty remindersNotice}"><p class="notice" role="status"><c:out value="${remindersNotice}" /></p></c:if>
		<p class="hint">끼니 30분 전에 오늘 지금까지 먹은 칼로리와 모자란 영양을 알려 드려요. 그 끼니의 글을 이미 올렸으면 보내지 않아요.</p>
		<c:if test="${not page.ready}"><p class="hint">끼니 알림은 아직 준비 중이에요. 설정은 저장해 둘 수 있어요.</p></c:if>

		<%-- form:checkbox: 체크하지 않아도 값이 가게 숨은 칸(_enabled 등)을 함께 만든다 (끄기도 저장되게) --%>
		<form:form modelAttribute="form" action="/me/account/reminders" method="post" data-wait="저장하는 중…">
			<input type="hidden" name="_csrf" value="${csrf}">
			<label class="checkbox"><form:checkbox path="enabled" /> 끼니 알림 받기</label>

			<fieldset class="choice reminder-meals">
				<legend>알릴 끼니와 시각</legend>
				<div class="reminder-meal">
					<label class="checkbox"><form:checkbox path="breakfastOn" /> 아침</label>
					<form:input path="breakfastAt" type="time" step="300" aria-label="아침 시각" />
				</div>
				<div class="reminder-meal">
					<label class="checkbox"><form:checkbox path="lunchOn" /> 점심</label>
					<form:input path="lunchAt" type="time" step="300" aria-label="점심 시각" />
				</div>
				<div class="reminder-meal">
					<label class="checkbox"><form:checkbox path="dinnerOn" /> 저녁</label>
					<form:input path="dinnerAt" type="time" step="300" aria-label="저녁 시각" />
				</div>
			</fieldset>
			<form:errors path="breakfastAt" cssClass="error" element="p" />
			<form:errors path="lunchAt" cssClass="error" element="p" />
			<form:errors path="dinnerAt" cssClass="error" element="p" />
			<p class="hint">고른 시각의 30분 전에 알려요. 예를 들어 점심을 12:00로 두면 11:30에 와요.</p>

			<label class="checkbox"><form:checkbox path="hideNumbers" /> 잠금 화면에 숫자 숨기기</label>
			<p class="hint">켜면 칼로리와 영양 숫자 없이 "점심 30분 전이에요"만 보여요.</p>
			<button type="submit">저장</button>
		</form:form>

		<section class="account-section reminder-devices">
			<h2>알림을 받는 기기</h2>
			<%-- 아래 script가 이 기기의 상태를 적고, 알맞은 단추 하나를 보인다 --%>
			<p class="hint" id="device-state">이 기기의 알림 상태를 확인하는 중이에요.</p>
			<button type="button" class="plain-button" id="device-on" hidden>이 기기에서 알림 받기</button>
			<button type="button" class="plain-button" id="device-off" hidden>이 기기 끊기</button>
			<p class="hint" id="ios-guide" hidden>아이폰과 아이패드는 사파리에서 공유 단추를 누르고 "홈 화면에 추가"를 고른 뒤, 홈 화면의 찍먹에서 이 화면을 열어 켜 주세요. (iOS 16.4 이상)</p>

			<c:if test="${not empty page.devices}">
				<ul class="login-records reminder-device-list">
					<c:forEach var="device" items="${page.devices}">
						<li data-endpoint="<c:out value='${device.endpoint}' />">
							<div class="record-head">
								<span class="record-label"><c:out value="${device.device}" /></span>
								<span class="record-when">${device.since}부터</span>
							</div>
						</li>
					</c:forEach>
				</ul>
				<form action="/me/account/reminders/test" method="post" data-wait="보내는 중…">
					<input type="hidden" name="_csrf" value="${csrf}">
					<button type="submit" class="plain-button">시험 알림 보내기</button>
				</form>
			</c:if>
			<p class="hint">기기는 5대까지예요. 더 켜면 가장 오래된 기기부터 끊겨요.</p>
			<p class="hint">그 기기에서 로그아웃하거나 로그인이 끝나면 그 기기의 알림도 멈춰요. 오래 받으려면 로그인할 때 "로그인 유지"를 골라 주세요.</p>
		</section>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
<script>
	// 이 기기에서 알림 받기 (JM-120): 서비스 워커(/sw.js)를 등록하고, 브라우저에 알림 허락을 받고, 푸시 자리를 만들어 서버에 저장한다
	// 서버에 푸시 열쇠가 없으면(준비 중) 단추를 보이지 않는다
	const ready = ${page.ready};
	const publicKey = '<c:out value="${page.publicKey}" />';
	const csrf = '${csrf}';
	const state = document.getElementById('device-state');
	const onButton = document.getElementById('device-on');
	const offButton = document.getElementById('device-off');
	const iosGuide = document.getElementById('ios-guide');
	const supported = 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
	// 아이폰과 아이패드의 사파리: 홈 화면에 추가한 찍먹에서만 웹 푸시가 된다 (navigator.standalone: 홈 화면에서 열었는지)
	// 아이패드의 사파리는 맥이라고 알려 오므로 손가락 터치가 되는 맥을 아이패드로 본다
	const ios = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
	const iosBrowser = ios && !navigator.standalone;

	if(!ready){
		state.textContent = '끼니 알림이 준비되면 여기서 켤 수 있어요.';
	}
	else if(!supported){
		state.textContent = iosBrowser ? '이 브라우저에서는 알림을 받을 수 없어요.' : '이 브라우저는 알림을 받을 수 없어요. 크롬이나 사파리에서 열어 주세요.';
		iosGuide.hidden = !iosBrowser;
	}
	else{
		navigator.serviceWorker.register('/sw.js').then(function(registration){
			return registration.pushManager.getSubscription();
		}).then(function(subscription){
			showState(subscription);
		}).catch(function(){
			state.textContent = '이 기기의 알림 상태를 확인하지 못했어요. 화면을 새로 고쳐 주세요.';
		});
	}

	// 이 기기가 받고 있는지 적는다: 브라우저의 푸시 자리가 서버의 기기 목록에 있고, 지금 서버의 공개 열쇠로 만든 자리면 받는 중
	// (서버의 열쇠를 바꾸면 앞서 만든 자리로는 보낼 수 없다. 그때는 다시 "받기"를 누르게 한다)
	function showState(subscription){
		const saved = subscription && sameKey(subscription) && Array.from(document.querySelectorAll('.reminder-device-list li')).some(function(item){
			return item.dataset.endpoint === subscription.endpoint;
		});
		if(Notification.permission === 'denied'){
			state.textContent = '이 브라우저에서 찍먹의 알림을 막아 두었어요. 브라우저나 휴대폰 설정에서 알림을 허용해 주세요.';
			return;
		}
		state.textContent = saved ? '이 기기에서 알림을 받고 있어요.' : '이 기기에서는 아직 알림을 받지 않아요.';
		onButton.hidden = saved;
		offButton.hidden = !saved;
	}

	onButton.addEventListener('click' , function(){
		onButton.disabled = true;
		// 알림 허락은 단추를 누른 때에만 물을 수 있다 (아이폰은 꼭 그렇다)
		Notification.requestPermission().then(function(permission){
			if(permission !== 'granted'){
				throw new Error('denied');
			}
			return navigator.serviceWorker.ready;
		}).then(function(registration){
			// 앞서 만든 자리가 있으면(다른 열쇠로 만들었거나 서버 목록에서 빠진 자리) 끊고 새로 만든다. 열쇠가 다르면 브라우저가 새로 만들기를 거절한다
			return registration.pushManager.getSubscription().then(function(old){
				return old ? old.unsubscribe() : true;
			}).then(function(){
				return registration.pushManager.subscribe({userVisibleOnly: true , applicationServerKey: keyBytes(publicKey)});
			});
		}).then(function(subscription){
			const keys = subscription.toJSON().keys || {};
			return post('/me/account/reminders/devices' , {endpoint: subscription.endpoint , p256dh: keys.p256dh || '' , auth: keys.auth || ''});
		}).then(function(response){
			if(!response.ok){
				throw new Error('server');
			}
			location.reload();
		}).catch(function(e){
			onButton.disabled = false;
			state.textContent = e.message === 'denied' ? '알림을 허락해야 받을 수 있어요. 브라우저나 휴대폰 설정에서 찍먹의 알림을 허용해 주세요.'
					: '알림을 켜지 못했어요. 잠시 뒤 다시 해 주세요.';
		});
	});

	offButton.addEventListener('click' , function(){
		offButton.disabled = true;
		navigator.serviceWorker.ready.then(function(registration){
			return registration.pushManager.getSubscription();
		}).then(function(subscription){
			if(!subscription){
				return null;
			}
			const endpoint = subscription.endpoint;
			return subscription.unsubscribe().then(function(){
				return post('/me/account/reminders/devices/remove' , {endpoint: endpoint});
			});
		}).then(function(){
			location.reload();
		}).catch(function(){
			offButton.disabled = false;
			state.textContent = '끊지 못했어요. 잠시 뒤 다시 해 주세요.';
		});
	});

	// 회원 화면의 form과 같이 _csrf를 실어 form 모양(application/x-www-form-urlencoded)으로 보낸다
	function post(url , values){
		const body = new URLSearchParams(values);
		body.append('_csrf' , csrf);
		return fetch(url , {method: 'POST' , body: body , credentials: 'same-origin'});
	}

	// 이 자리가 지금 서버의 공개 열쇠로 만든 것인지 (브라우저가 열쇠를 알려 주지 않으면 같다고 본다)
	function sameKey(subscription){
		const key = subscription.options && subscription.options.applicationServerKey;
		if(!key){
			return true;
		}
		const mine = keyBytes(publicKey);
		const theirs = new Uint8Array(key);
		return mine.length === theirs.length && mine.every(function(value , index){
			return value === theirs[index];
		});
	}

	// base64url 글자(서버의 공개 열쇠)를 브라우저가 받는 바이트로
	function keyBytes(text){
		const base64 = (text + '==='.slice((text.length + 3) % 4)).replace(/-/g , '+').replace(/_/g , '/');
		const raw = atob(base64);
		const bytes = new Uint8Array(raw.length);
		for(let i = 0; i < raw.length; i++){
			bytes[i] = raw.charCodeAt(i);
		}
		return bytes;
	}
</script>
</body>
</html>
