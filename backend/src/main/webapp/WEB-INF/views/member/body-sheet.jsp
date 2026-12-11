<%-- 결과지 사진으로 넣기의 첫 화면 (JM-119, 기획서 20.10의 8, 영양 기준 자료 6.3의 1, 2)
     사진을 고르면 회원번호 칸 자리에 검은 상자가 놓인다. 상자는 끌어 옮기고, 오른쪽 아래 동그라미를 끌어 크기를 바꾼다 (키보드는 화살표, Shift와 화살표)
     "가리고 읽기"를 누르면 브라우저가 사진을 긴 변 2048 px로 줄이고 상자를 칠한 JPEG를 새로 만들어 보낸다 (사진 속 위치 정보 같은 사진 정보는 이때 빠진다)
     가린 사진은 확인 화면에서 다시 보이려고 이 브라우저(sessionStorage)에만 잠시 둔다. 서버는 사진을 저장하지 않는다
     ${sheetNotice}: 읽은 값이 사라져 사진을 다시 고르게 할 때의 문구 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>결과지 사진으로 넣기 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/me/body#body-comps">← 몸</a>
		<h1>마이페이지</h1>
	</header>

	<c:set var="meTab" value="body" />
	<%@ include file="/WEB-INF/views/member/me-tabs.jspf" %>

	<div class="narrow member-page">
		<h2 class="comp-title">결과지 사진으로 넣기</h2>
		<c:if test="${not empty sheetNotice}"><p class="notice" role="status"><c:out value="${sheetNotice}" /></p></c:if>
		<p class="hint">인바디 같은 체성분 결과지를 찍거나 캡처한 사진을 골라 주세요. 회원번호 칸을 검은 상자로 가린 뒤, 가린 사진만 Google(Gemini)로 보내 칸을 읽어요. 사진은 찍먹에 저장하지 않아요.</p>

		<div class="sheet-pick" id="sheet-pick">
			<label for="sheet-file">결과지 사진</label>
			<input type="file" id="sheet-file" accept="image/*">
		</div>

		<div class="sheet-mask" id="sheet-mask" hidden>
			<p class="hint">검은 상자를 끌어 회원번호(전화번호) 칸 위에 놓아 주세요. 오른쪽 아래 동그라미를 끌면 크기가 바뀌어요.</p>
			<div class="sheet-stage" id="sheet-stage">
				<img id="sheet-image" alt="고른 결과지 사진">
				<div class="sheet-box" id="sheet-box" tabindex="0" aria-label="회원번호를 가리는 검은 상자. 화살표 키로 옮기고, Shift와 화살표 키로 크기를 바꿔요."><span class="sheet-handle" id="sheet-handle"></span></div>
			</div>
			<div class="comp-buttons">
				<button type="button" id="sheet-read">가리고 읽기</button>
				<button type="button" class="plain-button" id="sheet-again">다른 사진</button>
			</div>
		</div>
		<%-- 사진을 열지 못했을 때도 보이게 가리기 묶음 밖에 둔다 --%>
		<p class="error" id="sheet-error" role="alert" hidden></p>

		<p class="comp-add sheet-manual"><a href="/me/body/compositions/new">사진 없이 직접 입력</a></p>
		<input type="hidden" id="sheet-csrf" value="${csrf}">
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<script>
(function () {
	const file = document.getElementById('sheet-file');
	const pick = document.getElementById('sheet-pick');
	const mask = document.getElementById('sheet-mask');
	const stage = document.getElementById('sheet-stage');
	const image = document.getElementById('sheet-image');
	const box = document.getElementById('sheet-box');
	const handle = document.getElementById('sheet-handle');
	const readButton = document.getElementById('sheet-read');
	const againButton = document.getElementById('sheet-again');
	const error = document.getElementById('sheet-error');
	const csrf = document.getElementById('sheet-csrf').value;
	const readText = readButton.textContent;
	// 상자의 자리와 크기 (사진의 폭과 높이에 대한 %). 인바디 결과지의 회원번호 칸 자리에서 시작한다 (실제 결과지 7장으로 맞춤)
	const START = { left: 1.5, top: 5.5, width: 20, height: 4.5 };
	// 보내는 사진의 긴 변, 확인 화면에 다시 보일 사진의 긴 변 (px)
	const SEND_SIDE = 2048;
	const KEEP_SIDE = 1600;
	let rect = Object.assign({}, START);
	let objectUrl = null;
	// 읽는 동안에는 상자를 움직이지 못하게 한다 (보낸 사진과 확인 화면의 사진이 같게 가려지도록)
	let busy = false;
	// 끌고 있는 손가락(포인터)의 번호. 두 손가락이 함께 끌지 않게 하나만 따른다
	let dragging = null;

	function place() {
		box.style.left = rect.left + '%';
		box.style.top = rect.top + '%';
		box.style.width = rect.width + '%';
		box.style.height = rect.height + '%';
	}

	function clamp(value, min, max) {
		return Math.min(Math.max(value, min), max);
	}

	function showError(message) {
		error.textContent = message;
		error.hidden = !message;
	}

	function ready() {
		busy = false;
		readButton.disabled = false;
		againButton.disabled = false;
		readButton.textContent = readText;
	}

	file.addEventListener('change', function () {
		const chosen = file.files && file.files[0];
		if (!chosen) {
			return;
		}
		if (objectUrl) {
			URL.revokeObjectURL(objectUrl);
		}
		objectUrl = URL.createObjectURL(chosen);
		image.onload = function () {
			rect = Object.assign({}, START);
			place();
			pick.hidden = true;
			mask.hidden = false;
			showError('');
			box.focus({ preventScroll: true });
		};
		image.onerror = function () {
			showError('이 사진은 열 수 없어요. 다른 사진을 골라 주세요. (아이폰의 HEIC 사진은 캡처하거나 JPG로 바꿔 주세요)');
			pick.hidden = false;
			mask.hidden = true;
			// 같은 사진을 다시 골라도 알 수 있게 고른 파일을 비운다
			file.value = '';
		};
		image.src = objectUrl;
	});

	againButton.addEventListener('click', function () {
		file.value = '';
		mask.hidden = true;
		pick.hidden = false;
		showError('');
		file.click();
	});

	// 끌기: 누른 자리에서 움직인 만큼 상자를 옮기거나(상자를 끌 때) 크기를 바꾼다(동그라미를 끌 때)
	function drag(event, resize) {
		if (busy || dragging !== null) {
			return;
		}
		event.preventDefault();
		event.stopPropagation();
		const area = stage.getBoundingClientRect();
		const startX = event.clientX;
		const startY = event.clientY;
		const from = Object.assign({}, rect);
		const target = event.currentTarget;
		dragging = event.pointerId;
		target.setPointerCapture(event.pointerId);
		function move(e) {
			if (e.pointerId !== dragging) {
				return;
			}
			const dx = (e.clientX - startX) / area.width * 100;
			const dy = (e.clientY - startY) / area.height * 100;
			if (resize) {
				rect.width = clamp(from.width + dx, 3, 100 - from.left);
				rect.height = clamp(from.height + dy, 1.5, 100 - from.top);
			} else {
				rect.left = clamp(from.left + dx, 0, 100 - from.width);
				rect.top = clamp(from.top + dy, 0, 100 - from.height);
			}
			place();
		}
		function up(e) {
			if (e.pointerId !== dragging) {
				return;
			}
			dragging = null;
			target.removeEventListener('pointermove', move);
			target.removeEventListener('pointerup', up);
			target.removeEventListener('pointercancel', up);
		}
		target.addEventListener('pointermove', move);
		target.addEventListener('pointerup', up);
		target.addEventListener('pointercancel', up);
	}
	box.addEventListener('pointerdown', function (event) {
		drag(event, false);
	});
	handle.addEventListener('pointerdown', function (event) {
		drag(event, true);
	});

	// 키보드: 화살표로 옮기고, Shift와 화살표로 크기를 바꾼다
	box.addEventListener('keydown', function (event) {
		const step = 0.5;
		const keys = { ArrowLeft: [-step, 0], ArrowRight: [step, 0], ArrowUp: [0, -step], ArrowDown: [0, step] };
		const delta = keys[event.key];
		if (!delta || busy) {
			return;
		}
		event.preventDefault();
		if (event.shiftKey) {
			rect.width = clamp(rect.width + delta[0], 3, 100 - rect.left);
			rect.height = clamp(rect.height + delta[1], 1.5, 100 - rect.top);
		} else {
			rect.left = clamp(rect.left + delta[0], 0, 100 - rect.width);
			rect.top = clamp(rect.top + delta[1], 0, 100 - rect.height);
		}
		place();
	});

	// 사진을 줄여 그린 뒤 상자 자리(area)를 검게 칠한다. 이 그림만 보낸다. 그림을 만들 수 없으면 null
	// 칠하는 자리는 바깥쪽으로 반올림한다 (화면의 상자보다 한 픽셀이라도 좁게 칠하지 않게)
	function masked(side, area) {
		const scale = Math.min(1, side / Math.max(image.naturalWidth, image.naturalHeight));
		const canvas = document.createElement('canvas');
		canvas.width = Math.round(image.naturalWidth * scale);
		canvas.height = Math.round(image.naturalHeight * scale);
		const context = canvas.getContext('2d');
		if (!context) {
			return null;
		}
		context.drawImage(image, 0, 0, canvas.width, canvas.height);
		const left = Math.floor(area.left / 100 * canvas.width);
		const top = Math.floor(area.top / 100 * canvas.height);
		const right = Math.ceil((area.left + area.width) / 100 * canvas.width);
		const bottom = Math.ceil((area.top + area.height) / 100 * canvas.height);
		context.fillStyle = '#000';
		context.fillRect(left, top, right - left, bottom - top);
		return canvas;
	}

	// 확인 화면에서 다시 보일 가린 사진을 이 브라우저에만 둔다 (전에 둔 것은 지운다). 자리가 모자라면 확인 화면에 사진만 빠진다
	// 보낸 그림을 그대로 줄여 둔다: 확인 화면의 사진은 Google에 보낸 사진과 똑같이 가려져 있다
	function remember(next, sent) {
		const token = new URL(next, window.location.href).searchParams.get('read');
		try {
			Object.keys(sessionStorage).filter(function (key) {
				return key.indexOf('jm-sheet-') === 0;
			}).forEach(function (key) {
				sessionStorage.removeItem(key);
			});
			const scale = Math.min(1, KEEP_SIDE / Math.max(sent.width, sent.height));
			const copy = document.createElement('canvas');
			copy.width = Math.round(sent.width * scale);
			copy.height = Math.round(sent.height * scale);
			copy.getContext('2d').drawImage(sent, 0, 0, copy.width, copy.height);
			sessionStorage.setItem('jm-sheet-' + token, copy.toDataURL('image/jpeg', 0.85));
		} catch (e) {
			// 사진 없이 확인 화면을 연다
		}
	}

	function fail(message) {
		ready();
		showError(message);
	}

	readButton.addEventListener('click', function () {
		busy = true;
		readButton.disabled = true;
		againButton.disabled = true;
		readButton.textContent = '읽는 중… (5초쯤 걸려요)';
		showError('');
		// 누른 때의 상자 자리로 칠한다 (휴대폰이 그림을 만들 메모리가 모자라면 그림 없이 실패를 알린다)
		let sent = null;
		try {
			sent = masked(SEND_SIDE, Object.assign({}, rect));
		} catch (e) {
			sent = null;
		}
		if (!sent) {
			fail('사진을 만들지 못했어요. 다른 사진을 골라 주세요.');
			return;
		}
		send(sent);
	});

	// 가린 그림을 JPEG로 만들어 보낸다
	function send(sent) {
		sent.toBlob(function (blob) {
			if (!blob) {
				fail('사진을 만들지 못했어요. 다른 사진을 골라 주세요.');
				return;
			}
			const body = new FormData();
			body.append('_csrf', csrf);
			body.append('photo', blob, 'sheet.jpg');
			fetch('/me/body/compositions/read', { method: 'POST', body: body, credentials: 'same-origin' })
				.then(function (response) {
					return response.json();
				})
				.then(function (answer) {
					if (answer.next) {
						remember(answer.next, sent);
						window.location.href = answer.next;
						return;
					}
					fail(answer.message || '결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.');
				})
				.catch(function () {
					fail('결과지를 읽지 못했어요. 화면을 새로 고친 뒤 다시 해 주세요.');
				});
		}, 'image/jpeg', 0.9);
	}

	// 뒤로 가기로 되살아난 화면에서는 단추를 원래대로 돌려놓는다
	window.addEventListener('pageshow', ready);
})();
</script>
</body>
</html>
