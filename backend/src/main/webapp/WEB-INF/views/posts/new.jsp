<%-- 글쓰기 화면 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%-- Spring의 form 태그: 입력칸을 Controller가 넘긴 form 객체와 연결하고, 검사 메시지를 칸마다 보여 준다. --%>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>사진 올리기 - 찍먹</title>
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>사진 올리기</h1>
	</header>

	<%-- modelAttribute="form": Controller가 Model에 넣은 "form" 객체와 이 form을 연결한다. --%>
	<%-- enctype="multipart/form-data": 파일을 보낼 때 꼭 필요한 전송 방식 (없으면 파일 이름만 가고 내용은 안 간다) --%>
	<%-- cssClass="narrow": 입력칸이 너무 길어지지 않게 글쓰기 영역만 가운데 560px로 좁힌다. --%>
	<form:form modelAttribute="form" action="/posts" method="post" enctype="multipart/form-data" cssClass="narrow">

		<%-- 휴대폰에서 누르면 "사진 찍기 / 앨범에서 고르기"를 고를 수 있다. --%>
		<%-- accept: 고를 수 있는 파일 형식. 아이폰은 이 설정을 보고 HEIC 사진을 JPEG로 바꿔서 올린다. --%>
		<%-- multiple: 사진을 여러 장 고를 수 있다 (JM-56, 한 글에 4장까지). 고른 차례대로 올라가고 첫 장이 피드 카드에 나온다.
		     4장이 넘으면 아래 script가 고르기를 되돌리고, 서버도 다시 확인한다 (PostImageField) --%>
		<label for="image">사진 (4장까지)</label>
		<input type="file" id="image" name="image" accept="image/jpeg,image/png" multiple>
		<%-- 고른 사진의 작은 미리보기 (아래 script가 채운다). 사진을 고르기 전에는 숨겨 둔다 --%>
		<div class="photo-picks" id="photo-picks" hidden></div>
		<p class="hint">JPEG 또는 PNG. 큰 사진은 보내기 전에 이 화면에서 줄여요 (PNG는 한 장에 10MB까지). 첫 장이 피드에 보이고, 글에서는 모두 넘겨 볼 수 있어요. 올린 사진의 위치 정보(EXIF)는 지우고 저장해요.</p>
		<p class="hint">칼로리 분석을 위해 위치 정보를 지운 사진을 Google(Gemini)로 보내요.</p>
		<%-- form:errors: 이 칸에 검사 메시지가 있을 때만 <p class="error">메시지</p>를 만든다. --%>
		<form:errors path="image" cssClass="error" element="p" />

		<c:choose>
			<%-- 로그인한 회원 (JM-115): 닉네임과 비밀번호 칸이 없다. 로그인한 닉네임으로 올리고, 고치고 지우는 것은 로그인으로 한다.
			     누구로 올리는지는 따로 적지 않는다 (JM-137에서 뺐다. 올린 뒤 글에 닉네임이 보인다).
			     _csrf: 이 form을 우리 화면에서 보냈다는 표시 (회원 화면과 같다, MemberFormToken) --%>
			<c:when test="${not empty loginMember}">
				<input type="hidden" name="_csrf" value="${csrf}">
				<%-- 끼니와 먹은 날 (JM-51): 지금 시각으로 미리 골라져 있고, 사진을 고르면 아래 script가 사진을 찍은 시각으로 다시 고른다.
				     끼니는 공개(피드 카드와 글 화면), 먹은 날은 마이페이지의 내 기록에만 쓴다.
				     meals: 끼니 다섯 (Meal), firstDay, today: 고를 수 있는 날의 처음과 끝 (1년 전부터 오늘까지, PostController.addMealChoices) --%>
				<fieldset class="choice meal-choice">
					<legend>끼니</legend>
					<c:forEach var="meal" items="${meals}">
						<label class="checkbox"><form:radiobutton path="meal" value="${meal}" /> ${meal.label}</label>
					</c:forEach>
				</fieldset>
				<form:errors path="meal" cssClass="error" element="p" />
				<label for="eatenOn">먹은 날</label>
				<form:input path="eatenOn" type="date" min="${firstDay}" max="${today}" />
				<p class="hint" id="meal-hint">끼니는 피드에도 보이고, 먹은 날은 마이페이지의 내 기록에만 써요. 사진을 고르면 찍은 때로 다시 골라 둬요.</p>
				<form:errors path="eatenOn" cssClass="error" element="p" />
				<fieldset class="choice">
					<legend>누가 볼까요</legend>
					<label class="checkbox"><form:radiobutton path="visibility" value="PUBLIC" /> 모두에게 공개</label>
					<label class="checkbox"><form:radiobutton path="visibility" value="PRIVATE" /> 나만 보기</label>
				</fieldset>
				<p class="hint">나만 보기는 피드와 검색에 나오지 않고 마이페이지의 내 글에서만 보여요. 좋아요와 댓글은 받지 않아요. 올린 뒤에도 글 화면에서 바꿀 수 있어요.</p>
				<%-- 손으로 만든 요청이 PUBLIC, PRIVATE가 아닌 값을 보냈을 때의 문구 (JM-138). 전에는 문구 자리가 없어 아무 말 없이 이 화면이 다시 나왔다 --%>
				<form:errors path="visibility" cssClass="error" element="p" />
			</c:when>
			<c:otherwise>
				<%-- form:input path="nickname": name="nickname"인 입력칸. 검사에 걸려 화면이 다시 나올 때 입력했던 값이 그대로 채워진다. --%>
				<label for="nickname">닉네임</label>
				<form:input path="nickname" maxlength="20" />
				<form:errors path="nickname" cssClass="error" element="p" />

				<%-- form:password: 보안을 위해 화면이 다시 나올 때 값을 채우지 않는다. --%>
				<label for="password">비밀번호</label>
				<form:password path="password" maxlength="20" />
				<p class="hint">메모를 고치거나 글을 지울 때 필요해요. 잊으면 직접 고치거나 지울 수 없어요.</p>
				<form:errors path="password" cssClass="error" element="p" />
			</c:otherwise>
		</c:choose>

		<label for="memo">메모 (선택)</label>
		<form:textarea path="memo" maxlength="300" rows="3" />
		<form:errors path="memo" cssClass="error" element="p" />

		<%-- 칼로리 확정 방식 (JM-74, 고쳐 쓰는 AI). form:radiobutton: 둘 중 하나만 고르는 칸. 처음에는 "AI가 바로 확정"이 골라져 있다. --%>
		<%-- fieldset, legend: 선택 칸 여럿을 한 묶음으로 묶고 묶음의 이름을 붙인다 (화면 읽기 프로그램이 묶음 이름을 읽어 준다) --%>
		<fieldset class="choice">
			<legend>칼로리 확정 방식</legend>
			<label class="checkbox"><form:radiobutton path="confirmMode" value="AUTO" /> AI가 바로 확정해요</label>
			<label class="checkbox"><form:radiobutton path="confirmMode" value="USER" /> AI가 낸 후보를 보고 내가 확정할게요</label>
		</fieldset>
		<p class="hint">내가 확정하기를 고르면 AI가 음식마다 후보 세 개와 양을 내요. 글을 올리면 바로 맞는 것을 고르거나, 후보에 없으면 이름을 직접 적고, 양을 고쳐서 확정할 수 있어요. 확정은 한 번만 할 수 있고, 확정하지 않으면 AI의 첫 답이 그대로 보여요.</p>
		<form:errors path="confirmMode" cssClass="error" element="p" />

		<%-- 위치, 촬영 시각 제공 동의 (선택, 처음에는 체크되지 않은 상태) --%>
		<%-- form:checkbox: 체크하면 locationConsent=true가 전송된다. 체크를 안 했을 때도 false로 받을 수 있게 Spring이 숨은 칸을 함께 만든다. --%>
		<%-- 무엇을, 왜, 얼마나 보관하는지와 거부해도 불이익이 없다는 것을 체크박스 옆에 알린다. (기획서 8절) --%>
		<label class="checkbox">
			<form:checkbox path="locationConsent" />
			위치와 촬영 시각 제공에 동의해요 (선택)
		</label>
		<p class="hint">
			사진에 담긴 위치(GPS)와 찍은 시각을 지역별, 시간대별 음식 통계에 써요.
			위치는 다른 사람에게 공개되지 않아요. 동의하지 않아도 글을 올릴 수 있어요.
			<%-- target="_blank": 새 탭에서 연다 → 쓰던 글이 사라지지 않는다 --%>
			<a href="/privacy" target="_blank">개인정보처리방침</a>
		</p>
		<%-- 손으로 만든 요청이 true, false가 아닌 값을 보냈을 때의 문구 (JM-138). 전에는 문구 자리가 없어 아무 말 없이 이 화면이 다시 나왔다 --%>
		<form:errors path="locationConsent" cssClass="error" element="p" />

		<button type="submit">올리기</button>
	</form:form>

	<%-- 공통 바닥글 (개인정보처리방침 링크) --%>
	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>

<script>
	const form = document.querySelector('form');
	const button = form.querySelector('button[type="submit"]');

	// 한 글에 올릴 수 있는 사진 수 (JM-56, 서버의 PostPhoto.MAX_PER_POST와 같다)
	const MAX_PHOTOS = 4;
	const imageInput = document.getElementById('image');
	const photoPicks = document.getElementById('photo-picks');

	// 한 장의 최대 크기. 서버도 10MB에서 거절한다 (spring.servlet.multipart)
	const MAX_BYTES = 10 * 1024 * 1024;
	// 보내기 전에 줄이는 긴 변 (JM-103). 서버가 펼칠 때 줄이는 크기(ImageProcessor.READ_MAX_SIZE)와 같다
	const SEND_MAX_SIDE = 2560;
	// 줄인 사진의 JPEG 화질 (0 ~ 1). 서버가 한 번 더 줄여 0.85로 저장하므로 그보다 조금 높게 둔다
	const SEND_QUALITY = 0.9;
	// 이 화면에서 펼치는 가장 큰 화소 수. 서버가 받는 화소 수(app.image.max-pixels)와 같다
	const MAX_PIXELS = 50000000;

	form.addEventListener('submit', function (event) {
		// preventDefault(): form 제출을 멈춘다. 사진을 줄인 뒤(아래 prepareFiles) form.submit()으로 직접 보낸다 (JM-103)
		// form.submit()은 이 submit 이벤트를 다시 부르지 않는다
		event.preventDefault();
		const files = Array.from(imageInput.files);
		// 10MB가 넘는 사진은 보내기 전에 막는다. 여러 장이면 한 장씩 본다 (JM-56)
		// 서버도 10MB에서 거절하지만, 큰 파일을 끝까지 다 보낸 뒤에 거절당하면 그동안 기다려야 하므로 먼저 확인한다.
		// 줄이지 않는 사진(PNG 등)은 줄이기 전에 바로 본다
		if(files.some(function(file){ return !isShrinkable(file) && file.size > MAX_BYTES; })){
			alert('사진은 한 장에 10MB까지 올릴 수 있어요.');
			return;
		}

		// 여러 번 눌러서 같은 글이 여러 개 올라가는 것을 막는다. (휴대폰 테스트에서 5초 동안 9개가 올라간 문제)
		// 사진을 보내고 처리하는 데 몇 초가 걸리는데, 그동안 화면이 그대로면 사용자가 버튼을 또 누르게 된다.
		// → 첫 번째 누름에서 버튼을 바로 막고(disabled), 기다리는 중이라는 것을 글자로 보여 준다.
		// 줄이는 동안에는 사진 칸도 막는다: 그사이 사진을 다시 고르면 미리보기와 보내는 사진이 달라진다
		button.disabled = true;
		button.textContent = files.length > 0 ? '사진 줄이는 중…' : '올리는 중…';
		imageInput.disabled = true;
		// catch: 줄이기에서 생각하지 못한 문제가 나도 버튼이 멈춰 있지 않게, 고른 원본을 그대로 보낸다 (예전과 같다)
		prepareFiles(files).catch(function(){
			return files;
		}).then(function(ready){
			// 막힌 칸은 보내지 않으므로 보내기 전에 푼다
			imageInput.disabled = false;
			// 줄인 뒤에도 10MB가 넘는 사진: 이 브라우저가 펼치지 못한 JPEG
			if(ready.some(function(file){ return file.size > MAX_BYTES; })){
				alert('사진은 한 장에 10MB까지 올릴 수 있어요.');
				button.disabled = false;
				button.textContent = '올리기';
				return;
			}
			button.textContent = '올리는 중…';
			form.submit();
		});
	});

	// 사진을 고르면 (JM-56): 4장이 넘으면 고르기를 되돌리고, 아니면 고른 차례대로 작은 미리보기를 보여 준다
	// URL.createObjectURL: 고른 파일을 이 화면 안에서만 여는 임시 주소. 서버로 보내지 않는다. 다시 고르면 앞의 주소는 풀어 준다(revoke)
	imageInput.addEventListener('change', function(){
		photoPicks.querySelectorAll('img').forEach(function(img){
			URL.revokeObjectURL(img.src);
		});
		photoPicks.replaceChildren();
		const files = Array.from(imageInput.files);
		if (files.length > MAX_PHOTOS) {
			alert('사진은 ' + MAX_PHOTOS + '장까지 올릴 수 있어요. 다시 골라 주세요.');
			imageInput.value = '';
		}
		const picked = Array.from(imageInput.files);
		photoPicks.hidden = picked.length < 2;
		if (picked.length < 2) {
			return;
		}
		picked.forEach(function(file , index){
			const img = document.createElement('img');
			img.src = URL.createObjectURL(file);
			img.alt = (index + 1) + '번째 사진';
			photoPicks.appendChild(img);
		});
	});

	// 아이폰 Safari 등은 "뒤로 가기"를 하면 이전 화면을 그대로 되살린다(bfcache). 그러면 버튼이 막힌 채로 남아 있게 된다.
	// pageshow: 화면이 보일 때마다(되살아날 때 포함) 실행된다 → 버튼을 원래대로 돌려놓는다.
	window.addEventListener('pageshow', function () {
		button.disabled = false;
		button.textContent = '올리기';
		imageInput.disabled = false;
	});

	// 끼니와 먹은 날을 사진을 찍은 시각으로 다시 고른다 (JM-51, 회원의 글쓰기에만 칸이 있다)
	// 사진 파일 앞부분의 EXIF에서 찍은 시각(DateTimeOriginal)을 이 화면에서만 읽는다. 시각은 서버로 보내지 않고, 고른 끼니와 날만 간다
	// 회원이 끼니나 날짜를 직접 바꿨으면 건드리지 않는다. 고르는 규칙은 서버의 Meal.at, MealDay.guess와 같다 (고칠 때 함께 고친다)
	const mealInputs = form.querySelectorAll('input[name="meal"]');
	const dayInput = document.getElementById('eatenOn');
	const mealHint = document.getElementById('meal-hint');
	// 검사에 걸려 다시 온 화면(mealKept)이면 회원이 보낸 끼니와 날짜가 칸에 있으므로 처음부터 건드리지 않는다
	let mealTouched = ${mealKept == true};
	// 화면을 열 때 고른 끼니와 날짜. 사진을 바꿨는데 새 사진에서 찍은 시각을 못 읽으면 이 값으로 되돌린다 (앞 사진의 시각이 남지 않게)
	let firstMeal = null;
	let firstDay = null;
	let firstHint = null;
	// 사진을 빨리 두 번 바꾸면 앞 사진을 더 늦게 다 읽을 수 있다. 마지막에 고른 사진의 결과만 쓴다
	let latestFile = null;

	if(dayInput){
		const checkedMeal = form.querySelector('input[name="meal"]:checked');
		firstMeal = checkedMeal ? checkedMeal.value : null;
		firstDay = dayInput.value;
		firstHint = mealHint.textContent;
		mealInputs.forEach(function(input){
			input.addEventListener('change', function(){
				mealTouched = true;
			});
		});
		dayInput.addEventListener('change', function(){
			mealTouched = true;
		});
		document.getElementById('image').addEventListener('change', function(){
			const file = this.files[0];
			latestFile = file;
			if(mealTouched){
				return;
			}
			if(!file){
				restoreMeal();
				return;
			}
			readTakenAt(file).then(function(takenAt){
				if(file !== latestFile || mealTouched){
					return;
				}
				if(!takenAt || !pickMeal(takenAt)){
					restoreMeal();
				}
			});
		});
	}

	// 화면을 열 때 고른 끼니와 날짜, 안내 문구로 되돌린다
	function restoreMeal(){
		dayInput.value = firstDay;
		mealInputs.forEach(function(input){
			input.checked = input.value === firstMeal;
		});
		mealHint.textContent = firstHint;
	}

	// 찍은 시각("2026:12:09 12:31:05", 사진기의 시각)으로 끼니와 먹은 날을 고르고 true.
	// 모양이 틀리거나 고를 수 없는 날(1년보다 전, 오늘보다 뒤)이면 고르지 않고 false
	function pickMeal(takenAt){
		const parts = takenAt.match(/^(\d{4}):(\d{2}):(\d{2}) (\d{2}):(\d{2})/);
		if(!parts){
			return false;
		}
		const hour = Number(parts[4]);
		// 날짜 계산은 시간대가 끼어들지 않게 UTC로 한다. 0:00 ~ 4:59의 야식은 전날
		const day = new Date(Date.UTC(Number(parts[1]) , Number(parts[2]) - 1 , Number(parts[3])));
		if(hour < 5){
			day.setUTCDate(day.getUTCDate() - 1);
		}
		const dayText = day.toISOString().slice(0 , 10);
		if(dayText < dayInput.min || dayText > dayInput.max){
			return false;
		}
		let meal = 'LATE_NIGHT';
		if(hour >= 5 && hour < 11){
			meal = 'BREAKFAST';
		}
		else if(hour >= 11 && hour < 15){
			meal = 'LUNCH';
		}
		else if(hour >= 15 && hour < 17){
			meal = 'SNACK';
		}
		else if(hour >= 17 && hour < 21){
			meal = 'DINNER';
		}
		dayInput.value = dayText;
		mealInputs.forEach(function(input){
			input.checked = input.value === meal;
		});
		// JSP 안이라 템플릿 문자열(백틱과 달러 중괄호)을 쓰지 않는다: JSP가 그 중괄호를 EL로 먼저 읽는다
		mealHint.textContent = '사진을 찍은 때(' + Number(parts[2]) + '월 ' + Number(parts[3]) + '일 ' + parts[4] + ':' + parts[5]
				+ ')로 골라 뒀어요. 맞지 않으면 바꿔 주세요.';
		return true;
	}

	// JPEG 사진의 EXIF에서 찍은 시각을 읽는다. 없거나 읽을 수 없으면 null (PNG도 null)
	// 앞 256KB만 읽는다: EXIF는 파일 맨 앞쪽에 있다
	function readTakenAt(file){
		return file.slice(0 , 256 * 1024).arrayBuffer().then(function(buffer){
			try{
				return findTakenAt(new DataView(buffer));
			}catch(e){
				// 파일이 짧거나 모양이 틀려 범위 밖을 읽으면 RangeError
				return null;
			}
		}).catch(function(){
			return null;
		});
	}

	// JPEG는 FF D8로 시작하고, 조각마다 FF로 시작하는 표시 2바이트와 길이 2바이트가 붙는다.
	// EXIF는 FF E1 조각 안의 "Exif" 다음에 있는 TIFF 구조다. 그림 자료(FF DA)가 시작되면 그만 찾는다
	function findTakenAt(view){
		if(view.getUint16(0) !== 0xFFD8){
			return null;
		}
		let offset = 2;
		while(offset + 10 <= view.byteLength){
			const marker = view.getUint16(offset);
			if((marker & 0xFF00) !== 0xFF00 || marker === 0xFFDA){
				return null;
			}
			// 0x45786966: 글자 "Exif"
			if(marker === 0xFFE1 && view.getUint32(offset + 4) === 0x45786966){
				return readTiff(view , offset + 10);
			}
			offset += 2 + view.getUint16(offset + 2);
		}
		return null;
	}

	// TIFF: 첫 2바이트가 바이트 차례(II면 작은 자리부터, MM이면 큰 자리부터), 4바이트 뒤에 첫 목록(IFD0)의 자리.
	// 목록은 칸 수(2바이트)와 12바이트짜리 칸들이다. IFD0의 0x8769가 EXIF 목록의 자리이고 그 목록의 0x9003이 찍은 시각.
	// 없으면 IFD0의 0x0132(파일을 저장한 시각)를 쓴다
	function readTiff(view , start){
		const little = view.getUint16(start) === 0x4949;
		const ifd0 = start + view.getUint32(start + 4 , little);
		const exifPointer = findEntry(view , ifd0 , 0x8769 , little);
		if(exifPointer !== null){
			const exifIfd = start + view.getUint32(exifPointer + 8 , little);
			const original = findEntry(view , exifIfd , 0x9003 , little);
			if(original !== null){
				return readAscii(view , start , original , little);
			}
		}
		const saved = findEntry(view , ifd0 , 0x0132 , little);
		return saved === null ? null : readAscii(view , start , saved , little);
	}

	// 목록에서 그 번호(tag)의 칸이 시작하는 자리. 없으면 null
	function findEntry(view , ifd , tag , little){
		const count = view.getUint16(ifd , little);
		for(let i = 0; i < count; i++){
			const entry = ifd + 2 + i * 12;
			if(view.getUint16(entry , little) === tag){
				return entry;
			}
		}
		return null;
	}

	// 글자 칸: 길이가 4바이트보다 길면 값은 TIFF 시작에서 칸에 적힌 만큼 떨어진 곳에 있다 (찍은 시각은 20바이트)
	function readAscii(view , start , entry , little){
		const length = view.getUint32(entry + 4 , little);
		const at = length > 4 ? start + view.getUint32(entry + 8 , little) : entry + 8;
		let text = '';
		for(let i = 0; i < length - 1; i++){
			text += String.fromCharCode(view.getUint8(at + i));
		}
		return text;
	}

	// ===== 보내기 전에 사진 줄이기 (JM-103) =====
	// 휴대폰 사진(1,200만 화소, 3 ~ 5MB)을 그대로 보내면 휴대폰 데이터와 시간이 들고, 10MB가 넘는 사진은 올릴 수 없었다.
	// 서버는 어차피 긴 변 2560으로 펼쳐 1280으로 줄여 저장하므로, 이 화면에서 먼저 2560으로 줄여 보내도 저장되는 사진의 크기는 같다.
	// 서버의 검사와 처리(형식, 화소 수, EXIF 지우기, 위치 동의)는 그대로다. 이 화면이 줄이지 못하면 예전처럼 원본을 보낸다.

	// 이 화면에서 줄이는 사진: JPEG와 HEIC (HEIC는 이 브라우저가 펼칠 수 있을 때만 바뀐다)
	function isShrinkable(file){
		return file.type === 'image/jpeg' || isHeic(file);
	}

	function isHeic(file){
		return /^image\/hei[cf]/.test(file.type) || /\.hei[cf]$/i.test(file.name);
	}

	// 고른 사진들을 보낼 모양으로 준비하고, 보낼 파일들을 돌려준다
	// 줄인 사진이 있으면 사진 칸의 파일을 줄인 것으로 바꾼다 (DataTransfer: 파일 목록을 새로 만드는 브라우저 도구)
	// 바꿀 수 없는 브라우저면 고른 원본을 그대로 보낸다
	async function prepareFiles(files){
		const ready = [];
		for(const file of files){
			ready.push(await shrinkPhoto(file));
		}
		if(ready.every(function(file , index){ return file === files[index]; })){
			return files;
		}
		try{
			const transfer = new DataTransfer();
			ready.forEach(function(file){
				transfer.items.add(file);
			});
			imageInput.files = transfer.files;
			// 바꾸기가 말없이 안 되는 브라우저도 있을 수 있어, 칸에 든 파일의 크기를 하나씩 맞춰 본다
			const now = Array.from(imageInput.files);
			if(now.length === ready.length && now.every(function(file , index){ return file.size === ready[index].size; })){
				return ready;
			}
		}catch(e){
			// 아주 옛 브라우저: 원본을 보낸다
		}
		return files;
	}

	// 긴 변이 2560보다 긴 JPEG를 긴 변 2560의 JPEG로 줄인다. 이 브라우저가 펼칠 수 있는 HEIC(사파리)도 JPEG로 바꾼다
	// 위치와 찍은 시각은 원본의 EXIF 조각을 새 JPEG에 그대로 옮겨 붙인다 → 서버가 예전처럼 읽고 지운다 (위치는 동의한 경우만 저장)
	// PNG(그림, 화면 캡처)는 투명한 곳과 글자가 상하지 않게 그대로 보낸다. 줄이다 문제가 생기면 원본을 돌려준다
	async function shrinkPhoto(file){
		try{
			if(!isShrinkable(file)){
				return file;
			}
			// 브라우저가 사진을 EXIF 방향대로 세워서 그리는지 본다 (CSS image-orientation, 요즘 브라우저는 모두 from-image)
			// 세우지 않는 옛 브라우저에서 그리면 방향 칸을 어떻게 고쳐도 맞추기 어려워 원본을 보낸다
			if(getComputedStyle(document.documentElement).imageOrientation !== 'from-image'){
				return file;
			}
			const heic = isHeic(file);
			// EXIF는 파일 맨 앞쪽에 있어 앞 256KB만 읽는다 (사진 전체를 메모리에 올리지 않게)
			// HEIC의 EXIF는 JPEG 조각 모양이 아니라 옮기지 못한다 (위치와 시각 없이 올라간다. 예전에는 아예 거절됐다)
			const exif = heic ? null : findExifSegment(new Uint8Array(await file.slice(0 , 256 * 1024).arrayBuffer()));
			const image = await loadImage(file);
			const width = image.naturalWidth;
			const height = image.naturalHeight;
			const longSide = Math.max(width , height);
			if(!heic && longSide <= SEND_MAX_SIDE){
				return file;
			}
			// 서버가 받는 화소 수(5,000만, app.image.max-pixels)보다 큰 사진은 펼치지 않는다. 예전에도 거절됐고,
			// 휴대폰에서 펼치면 메모리가 모자라 화면이 다시 열릴 수 있다. naturalWidth는 머리만 읽은 값이고 실제로 펼치는 것은 drawImage다
			if(width * height > MAX_PIXELS){
				return file;
			}
			const scale = Math.min(1 , SEND_MAX_SIDE / longSide);
			const canvas = document.createElement('canvas');
			canvas.width = Math.round(width * scale);
			canvas.height = Math.round(height * scale);
			const context = canvas.getContext('2d');
			context.imageSmoothingQuality = 'high';
			context.drawImage(image , 0 , 0 , canvas.width , canvas.height);
			const blob = await new Promise(function(resolve){
				canvas.toBlob(resolve , 'image/jpeg' , SEND_QUALITY);
			});
			// 캔버스가 쥔 메모리를 바로 돌려준다 (아이폰 사파리는 캔버스 메모리의 합에 한도가 있다)
			canvas.width = 0;
			canvas.height = 0;
			if(!blob){
				return file;
			}
			let bytes = new Uint8Array(await blob.arrayBuffer());
			if(exif){
				bytes = withExif(bytes , exifForUpright(exif));
			}
			// 줄였는데 오히려 커지면(아주 드물다) 원본을 보낸다
			if(!heic && bytes.length >= file.size){
				return file;
			}
			const name = file.name.replace(/\.[^.]*$/ , '') + '.jpg';
			return new File([bytes] , name , {type: 'image/jpeg' , lastModified: file.lastModified});
		}catch(e){
			return file;
		}
	}

	// 파일을 그림으로 펼친다. image-orientation이 from-image인 브라우저는 펼치면서 EXIF 방향대로 세워 준다 (naturalWidth도 세운 크기)
	// 펼치지 못하면(크롬의 HEIC, 깨진 파일) 실패 → shrinkPhoto가 원본을 보낸다. 15초 안에 끝나지 않아도 실패로 본다
	function loadImage(file){
		return new Promise(function(resolve , reject){
			const url = URL.createObjectURL(file);
			const image = new Image();
			const timer = setTimeout(function(){
				URL.revokeObjectURL(url);
				reject(new Error('사진을 펼치는 데 너무 오래 걸림'));
			} , 15000);
			image.onload = function(){
				clearTimeout(timer);
				URL.revokeObjectURL(url);
				resolve(image);
			};
			image.onerror = function(){
				clearTimeout(timer);
				URL.revokeObjectURL(url);
				reject(new Error('사진을 펼칠 수 없음'));
			};
			image.src = url;
		});
	}

	// JPEG 앞부분의 조각들을 그림 자료(FF DA) 앞까지 훑어, 첫 EXIF 조각(FF E1 + "Exif" 0 0)을 통째로 돌려준다. 없으면 null
	// 조각 = FF와 종류 1바이트, 길이 2바이트(길이 칸 포함), 내용. 조각 앞의 채움 바이트(FF가 더 붙은 것)는 건너뛴다 (서버와 같다)
	// 앞부분만 읽었으므로 조각이 읽은 곳 밖으로 이어지면 옮기지 않는다 (잘린 조각을 붙이면 JPEG가 깨진다)
	function findExifSegment(bytes){
		const view = new DataView(bytes.buffer , bytes.byteOffset , bytes.byteLength);
		if(view.getUint16(0) !== 0xFFD8){
			return null;
		}
		let offset = 2;
		while(offset + 4 <= view.byteLength){
			if(view.getUint8(offset) !== 0xFF){
				return null;
			}
			if(view.getUint8(offset + 1) === 0xFF){
				offset++;
				continue;
			}
			const marker = view.getUint8(offset + 1);
			if(marker === 0xDA){
				return null;
			}
			const length = view.getUint16(offset + 2);
			// 0x45786966: 글자 "Exif", 그 뒤 0 0 (서버의 PhotoMetadataReader와 같은 여섯 바이트)
			if(marker === 0xE1 && offset + 10 <= view.byteLength && view.getUint32(offset + 4) === 0x45786966
					&& view.getUint16(offset + 8) === 0){
				if(offset + 2 + length > bytes.length){
					return null;
				}
				return bytes.slice(offset , offset + 2 + length);
			}
			offset += 2 + length;
		}
		return null;
	}

	// 옮겨 붙일 EXIF 조각: 그림을 이미 세워서 그렸으므로 방향 칸(0x0112)을 1(그대로)로 바꾼다. 안 바꾸면 서버가 한 번 더 돌린다
	function exifForUpright(exif){
		const segment = exif.slice();
		const view = new DataView(segment.buffer);
		// 조각 머리 10바이트(FF E1, 길이 2, "Exif" 4, 0 0) 뒤가 TIFF다. 첫 2바이트가 바이트 차례(II면 작은 자리부터)
		const tiff = 10;
		const little = view.getUint16(tiff) === 0x4949;
		const ifd0 = tiff + view.getUint32(tiff + 4 , little);
		const count = view.getUint16(ifd0 , little);
		for(let i = 0; i < count; i++){
			const entry = ifd0 + 2 + i * 12;
			// 형식 3(SHORT), 개수 1인 방향 칸만 고친다. 값은 칸 안의 앞 2바이트
			if(view.getUint16(entry , little) === 0x0112 && view.getUint16(entry + 2 , little) === 3
					&& view.getUint32(entry + 4 , little) === 1){
				view.setUint16(entry + 8 , 1 , little);
				break;
			}
		}
		return segment;
	}

	// 줄인 JPEG에 EXIF 조각을 끼운다. 캔버스가 만든 JPEG는 시작 표시(FF D8) 다음에 JFIF 조각(FF E0)이 오기도 해서, 그 뒤에 둔다
	function withExif(jpeg , segment){
		let at = 2;
		if(jpeg[2] === 0xFF && jpeg[3] === 0xE0){
			at = 4 + ((jpeg[4] << 8) | jpeg[5]);
		}
		const result = new Uint8Array(jpeg.length + segment.length);
		result.set(jpeg.subarray(0 , at) , 0);
		result.set(segment , at);
		result.set(jpeg.subarray(at) , at + segment.length);
		return result;
	}
</script>
</body>
</html>
