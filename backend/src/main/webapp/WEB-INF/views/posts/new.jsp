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
		<p class="hint">JPEG 또는 PNG, 한 장에 10MB까지. 첫 장이 피드에 보이고, 글에서는 모두 넘겨 볼 수 있어요. 올린 사진의 위치 정보(EXIF)는 지우고 저장해요.</p>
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

	form.addEventListener('submit', function (event) {
		// 10MB가 넘는 사진은 보내기 전에 막는다. 여러 장이면 한 장씩 본다 (JM-56)
		// 서버도 10MB에서 거절하지만, 큰 파일을 끝까지 다 보낸 뒤에 거절당하면 그동안 기다려야 하므로 먼저 확인한다.
		const files = Array.from(imageInput.files);
		if (files.some(function(file){ return file.size > 10 * 1024 * 1024; })) {
			// preventDefault(): form 제출을 멈춘다.
			event.preventDefault();
			alert('사진은 한 장에 10MB까지 올릴 수 있어요.');
			return;
		}

		// 여러 번 눌러서 같은 글이 여러 개 올라가는 것을 막는다. (휴대폰 테스트에서 5초 동안 9개가 올라간 문제)
		// 사진을 보내고 처리하는 데 몇 초가 걸리는데, 그동안 화면이 그대로면 사용자가 버튼을 또 누르게 된다.
		// → 첫 번째 누름에서 버튼을 바로 막고(disabled), 기다리는 중이라는 것을 글자로 보여 준다.
		button.disabled = true;
		button.textContent = '올리는 중…';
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
</script>
</body>
</html>
