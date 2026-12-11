<%-- 체성분 직접 입력과 고치기 (JM-118, 기획서 20.10의 9, 영양 기준 자료 6.1, 6.2). 칸은 인바디 결과지를 기준으로 했다
     기본 칸(검사일, 체중, 골격근량, 체지방량, 체지방률)은 펼쳐 두고, 연구항목과 더 보기는 접어 둔다 (값이나 고칠 칸이 있으면 펼친다)
     ${bodyCompForm}: 칸의 값, ${checked}: 칸을 채우고 맞춰 본 결과 (BodyCompCheck.Result, 처음 넣는 화면에는 없다)
     ${compId}: 고치는 측정의 번호 (넣기면 없다), ${hasComps}: 측정이 이미 있는지 (없으면 동의 칸)
     결과지 사진의 확인 화면도 이 화면이다 (JM-119, 기획서 20.10의 8, 영양 기준 자료 6.3의 3 ~ 5). 그때 더 있는 것:
     ${sheet}: 확인 화면인지, ${sheetToken}: 읽은 값의 열쇠 (사라졌으면 없다), ${sheetRead}: AI가 읽은 숫자 칸 수,
     ${sheetHistory}: 신체변화의 줄 (BodySheetController.HistoryRow), ${sheetImportable}: 그 가운데 가져올 수 있는 줄 수,
     ${sheetHistoryChecked}: 다시 보이는 화면에서 "지난 측정도 가져오기"를 골랐었는지, ${sheetHeight}: 결과지의 신장 (읽었을 때만) --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${sheet ? '결과지 확인' : (empty compId ? '체성분 직접 입력' : '체성분 측정')} - 찍먹</title>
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
		<h2 class="comp-title">${sheet ? '결과지 확인' : (empty compId ? '체성분 직접 입력' : '체성분 측정')}</h2>
		<c:choose>
			<c:when test="${sheet}">
				<%-- 가린 사진은 읽기 화면이 이 브라우저(sessionStorage)에 둔 것을 보인다. 서버는 사진을 갖고 있지 않다 --%>
				<figure class="sheet-photo" id="sheet-photo" hidden<c:if test="${not empty sheetToken}"> data-sheet-keep</c:if>>
					<div class="sheet-photo-frame"><img id="sheet-photo-image" alt="회원번호를 가린 결과지 사진"></div>
					<figcaption class="hint">사진을 누르면 크게 보여요 (한 번 더 누르면 작게).</figcaption>
				</figure>
				<c:choose>
					<c:when test="${not empty sheetToken}">
						<p class="hint">AI가 결과지에서 숫자 칸 ${sheetRead}개를 읽어 뜻별로 묶었어요. 사진과 다른 칸만 고친 뒤 "확인하고 저장"을 눌러 주세요. 빈칸은 AI가 읽지 못한 칸이에요.</p>
						<c:if test="${not empty sheetHeight}"><p class="hint">BMI는 결과지의 신장 ${sheetHeight} cm로 맞춰 봐요.</p></c:if>
						<%-- 폰: 사진을 위에 두지 않고, 칸을 내려 보는 동안 위에 붙어 있는 단추로 크게 연다 (사진이 있을 때만 화면의 스크립트가 보인다) --%>
						<button type="button" class="sheet-photo-bar" id="sheet-photo-bar" hidden>결과지 사진 보기</button>
					</c:when>
					<c:otherwise>
						<p class="hint">읽은 지 오래되어 사진과 신체변화는 지웠어요. 칸은 그대로 저장할 수 있어요.</p>
					</c:otherwise>
				</c:choose>
			</c:when>
			<c:otherwise>
				<p class="hint">인바디 같은 체성분 결과지의 값을 옮겨 적어요. 검사일 말고는 비워 둘 수 있어요. 제지방량, 체지방률, BMI는 비워 두면 다른 칸으로 계산해 채워요 (BMI는 몸 정보의 키로).</p>
			</c:otherwise>
		</c:choose>

		<c:set var="formAction" value="${sheet ? '/me/body/compositions/photo' : (empty compId ? '/me/body/compositions' : '/me/body/compositions/' += compId)}" />
		<form:form modelAttribute="bodyCompForm" action="${formAction}" method="post" class="body-form comp-form" data-wait="저장하는 중…">
			<input type="hidden" name="_csrf" value="${csrf}">
			<c:if test="${sheet and not empty sheetToken}"><input type="hidden" name="read" value="${sheetToken}"></c:if>
			<form:errors cssClass="error" element="p" />

			<%-- 맞춰 보기(영양 기준 자료 6.2)에 걸린 것: 무엇이 어긋났는지. 칸은 아래에서 노랗게 --%>
			<c:if test="${not empty checked and not empty checked.mismatches}">
				<div class="comp-mismatch" role="status">
					<p><strong>결과지와 한 번 더 확인해 주세요</strong></p>
					<ul>
						<c:forEach var="mismatch" items="${checked.mismatches}"><li><c:out value="${mismatch.message}" /></li></c:forEach>
					</ul>
					<p class="hint">결과지가 맞을 수도 있어요. 결과지와 같으면 "이대로 저장"을 눌러 주세요.</p>
				</div>
			</c:if>

			<c:choose>
				<c:when test="${sheet}">
					<%-- 결과지 확인 (JM-119 초안 2, 뜻별로 묶은 표): 인바디 결과지의 차례 대신 뜻별로 묶고 한 줄에 한 칸씩.
					     기종을 맨 위에, 검사일과 시각은 한 줄에 둔다 (좁은 폰에서는 두 줄) --%>
					<section class="comp-group">
						<h3>측정</h3>
						<div class="comp-row comp-row-text<c:if test="${not empty checked and checked.flagged('deviceModel')}"> comp-flag</c:if>">
							<label for="deviceModel">기종</label>
							<form:input path="deviceModel" maxlength="30" autocomplete="off" />
							<form:errors path="deviceModel" cssClass="error" element="p" />
						</div>
						<div class="comp-row comp-row-when">
							<div>
								<label for="measuredDate">검사일</label>
								<form:input path="measuredDate" type="date" min="2000-01-01" />
							</div>
							<div>
								<label for="measuredTime">시각</label>
								<form:input path="measuredTime" type="time" />
							</div>
							<form:errors path="measuredDate" cssClass="error" element="p" />
							<form:errors path="measuredTime" cssClass="error" element="p" />
						</div>
					</section>
					<section class="comp-group">
						<h3>몸무게</h3>
						<c:set var="f" value="weightKg" /><c:set var="fl" value="체중" /><c:set var="fu" value="kg" /><c:set var="fm" value="decimal" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="bmi" /><c:set var="fl" value="BMI" /><c:set var="fu" value="kg/m²" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
					</section>
					<section class="comp-group">
						<h3>근육</h3>
						<c:set var="f" value="skeletalMuscleKg" /><c:set var="fl" value="골격근량" /><c:set var="fu" value="kg" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="fatFreeMassKg" /><c:set var="fl" value="제지방량" /><c:set var="fu" value="kg" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="proteinKg" /><c:set var="fl" value="단백질" /><c:set var="fu" value="kg" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
					</section>
					<section class="comp-group">
						<h3>지방</h3>
						<c:set var="f" value="bodyFatKg" /><c:set var="fl" value="체지방량" /><c:set var="fu" value="kg" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="bodyFatPct" /><c:set var="fl" value="체지방률" /><c:set var="fu" value="%" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="visceralFatLevel" /><c:set var="fl" value="내장지방레벨" /><c:set var="fu" value="" /><c:set var="fm" value="numeric" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="waistCm" /><c:set var="fl" value="허리둘레" /><c:set var="fu" value="cm" /><c:set var="fm" value="decimal" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="waistHipRatio" /><c:set var="fl" value="복부지방률" /><c:set var="fu" value="" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
					</section>
					<section class="comp-group">
						<h3>몸속 물과 무기질</h3>
						<c:set var="f" value="totalBodyWaterL" /><c:set var="fl" value="체수분" /><c:set var="fu" value="L" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="mineralKg" /><c:set var="fl" value="무기질" /><c:set var="fu" value="kg" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
					</section>
					<section class="comp-group">
						<h3>에너지와 점수</h3>
						<c:set var="f" value="bmrKcal" /><c:set var="fl" value="기초대사량" /><c:set var="fu" value="kcal" /><c:set var="fm" value="numeric" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="inbodyScore" /><c:set var="fl" value="인바디점수" /><c:set var="fu" value="점" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
						<c:set var="f" value="phaseAngleDeg" /><c:set var="fl" value="위상각" /><c:set var="fu" value="°" /><c:set var="fm" value="decimal" />
						<%@ include file="/WEB-INF/views/member/comp-row.jspf" %>
					</section>
				</c:when>
				<c:otherwise>
				<div class="body-pair">
					<div>
						<label for="measuredDate">검사일</label>
						<form:input path="measuredDate" type="date" min="2000-01-01" />
					</div>
					<div>
						<label for="measuredTime">검사 시각 <span class="optional">(비워도 돼요)</span></label>
						<form:input path="measuredTime" type="time" />
					</div>
				</div>
				<form:errors path="measuredDate" cssClass="error" element="p" />
				<form:errors path="measuredTime" cssClass="error" element="p" />

				<div class="comp-grid">
					<c:set var="f" value="weightKg" /><c:set var="fl" value="체중" /><c:set var="fu" value="kg" /><c:set var="fp" value="예: 68.0" /><c:set var="fm" value="decimal" />
					<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
					<c:set var="f" value="skeletalMuscleKg" /><c:set var="fl" value="골격근량" /><c:set var="fp" value="예: 30.1" />
					<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
					<c:set var="f" value="bodyFatKg" /><c:set var="fl" value="체지방량" /><c:set var="fp" value="예: 13.6" />
					<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
					<c:set var="f" value="bodyFatPct" /><c:set var="fl" value="체지방률" /><c:set var="fu" value="%" /><c:set var="fp" value="예: 20.0" />
					<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
				</div>

				<details class="comp-more"<c:if test="${researchOpen}"> open</c:if>>
					<summary>연구항목 (제지방량, 기초대사량, 내장지방레벨, 허리둘레, 복부지방률)</summary>
					<div class="comp-grid">
						<c:set var="f" value="fatFreeMassKg" /><c:set var="fl" value="제지방량" /><c:set var="fu" value="kg" /><c:set var="fp" value="예: 54.4" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="bmrKcal" /><c:set var="fl" value="기초대사량" /><c:set var="fu" value="kcal" /><c:set var="fp" value="예: 1545" /><c:set var="fm" value="numeric" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="visceralFatLevel" /><c:set var="fl" value="내장지방레벨" /><c:set var="fu" value="" /><c:set var="fp" value="예: 6" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="waistCm" /><c:set var="fl" value="허리둘레" /><c:set var="fu" value="cm" /><c:set var="fp" value="예: 82.5" /><c:set var="fm" value="decimal" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="waistHipRatio" /><c:set var="fl" value="복부지방률" /><c:set var="fu" value="" /><c:set var="fp" value="예: 0.88" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
					</div>
				</details>

				<details class="comp-more"<c:if test="${moreOpen}"> open</c:if>>
					<summary>더 보기 (체수분, 단백질, 무기질, BMI, 인바디점수, 위상각, 기종)</summary>
					<div class="comp-grid">
						<c:set var="f" value="totalBodyWaterL" /><c:set var="fl" value="체수분" /><c:set var="fu" value="L" /><c:set var="fp" value="예: 39.9" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="proteinKg" /><c:set var="fl" value="단백질" /><c:set var="fu" value="kg" /><c:set var="fp" value="예: 10.7" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="mineralKg" /><c:set var="fl" value="무기질" /><c:set var="fp" value="예: 3.77" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="bmi" /><c:set var="fl" value="BMI" /><c:set var="fu" value="kg/m²" /><c:set var="fp" value="예: 22.6" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="inbodyScore" /><c:set var="fl" value="인바디점수" /><c:set var="fu" value="점" /><c:set var="fp" value="예: 78" /><c:set var="fm" value="numeric" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
						<c:set var="f" value="phaseAngleDeg" /><c:set var="fl" value="위상각" /><c:set var="fu" value="°" /><c:set var="fp" value="예: 5.8" /><c:set var="fm" value="decimal" />
						<%@ include file="/WEB-INF/views/member/comp-field.jspf" %>
					</div>
					<div class="comp-field<c:if test="${not empty checked and checked.flagged('deviceModel')}"> comp-flag</c:if>">
						<label for="deviceModel">기종</label>
						<form:input path="deviceModel" maxlength="30" placeholder="예: InBody270S" autocomplete="off" />
						<form:errors path="deviceModel" cssClass="error" element="p" />
					</div>
				</details>
				</c:otherwise>
			</c:choose>

			<%-- 결과지의 신체변화 (영양 기준 자료 6.3의 5): 지난 측정의 체중, 골격근량, 체지방률. 고르면 측정이 없는 날의 줄만 넣는다
			     고르는 한 줄만 보이고, 어떤 측정인지는 접어 둔다 (초안 2) --%>
			<c:if test="${sheet and not empty sheetHistory}">
				<div class="sheet-history">
					<c:choose>
						<c:when test="${sheetImportable > 0}">
							<label class="checkbox"><input type="checkbox" name="history" value="true"<c:if test="${sheetHistoryChecked}"> checked</c:if>> 결과지의 지난 측정 ${sheetImportable}개도 가져오기</label>
						</c:when>
						<c:otherwise>
							<p class="hint">결과지의 신체변화에서 가져올 지난 측정이 없어요.</p>
						</c:otherwise>
					</c:choose>
					<details>
						<summary>어떤 측정인지 보기</summary>
						<ul>
							<c:forEach var="row" items="${sheetHistory}">
								<li<c:if test="${not row.importable}"> class="sheet-history-skip"</c:if>><span class="sheet-history-when">${row.when}</span> <c:out value="${row.values}" /><c:if test="${not empty row.note}"> <small>(${row.note})</small></c:if></li>
							</c:forEach>
						</ul>
					</details>
				</div>
			</c:if>

			<%-- 체성분은 건강에 관한 정보라서 처음 넣을 때 따로 동의를 받는다 (기획서 20.11). 모두 지우면 동의를 거두는 것과 같다 --%>
			<c:if test="${not hasComps}">
				<label class="checkbox body-consent"><form:checkbox path="consent" /> 체성분 측정값을 내 기록과 체성분 기준 하루 칼로리를 계산하는 데 쓰는 것에 동의해요. (필수)</label>
				<c:choose>
					<c:when test="${sheet}">
						<p class="hint">확인한 값은 찍먹 서버에만 저장해요. 결과지 사진은 칸을 읽는 데만 쓰고 저장하지 않아요. 몸 화면의 "체성분 모두 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).</p>
					</c:when>
					<c:otherwise>
						<p class="hint">찍먹 서버에만 저장하고 AI에는 보내지 않아요. 몸 화면의 "체성분 모두 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).</p>
					</c:otherwise>
				</c:choose>
				<form:errors path="consent" cssClass="error" element="p" />
			</c:if>

			<div class="comp-buttons">
				<button type="submit">${sheet ? '확인하고 저장' : '저장'}</button>
				<c:if test="${not empty checked and not empty checked.mismatches}">
					<button type="submit" name="accept" value="true" class="plain-button">이대로 저장</button>
				</c:if>
			</div>
		</form:form>

		<c:if test="${not empty compId}">
			<form action="/me/body/compositions/${compId}/delete" method="post" class="account-section body-delete" data-wait="지우는 중…">
				<input type="hidden" name="_csrf" value="${csrf}">
				<h2>이 측정 지우기</h2>
				<p class="hint">이 측정 한 줄을 바로 지워요. 되돌릴 수 없어요.</p>
				<button type="submit" class="plain-button">측정 지우기</button>
			</form>
		</c:if>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
<c:if test="${sheet and not empty sheetToken}">
<%-- 폰에서 "결과지 사진 보기"를 누르면 화면 가득 사진을 보인다. 아무 곳이나 누르거나 Esc로 닫는다 --%>
<div class="sheet-light" id="sheet-light" hidden>
	<button type="button" class="sheet-light-close" id="sheet-light-close">닫기</button>
	<img id="sheet-light-image" alt="회원번호를 가린 결과지 사진">
</div>
<script>
// 결과지 확인 화면: 읽기 화면이 이 브라우저에 둔 가린 사진을 위에 보인다 (다른 기기나 창에서 열면 사진 없이 칸만)
(function () {
	const photo = sessionStorage.getItem('jm-sheet-${sheetToken}');
	if (photo) {
		const figure = document.getElementById('sheet-photo');
		const image = document.getElementById('sheet-photo-image');
		image.src = photo;
		figure.hidden = false;
		// 넓은 화면에서는 사진을 왼쪽에, 칸을 오른쪽에 둔다 (app.css의 sheet-review)
		figure.parentElement.classList.add('sheet-review');
		// 누르면 사진을 제 크기로 보이고, 틀 안에서 밀어 볼 수 있게 한다
		image.addEventListener('click', function () {
			figure.classList.toggle('sheet-zoom');
		});

		// 폰 (좁은 화면): 위에 붙은 단추로 사진을 화면 가득 연다
		const bar = document.getElementById('sheet-photo-bar');
		const light = document.getElementById('sheet-light');
		const close = document.getElementById('sheet-light-close');
		document.getElementById('sheet-light-image').src = photo;
		bar.hidden = false;
		function hide() {
			light.hidden = true;
			bar.focus();
		}
		bar.addEventListener('click', function () {
			light.hidden = false;
			close.focus();
		});
		light.addEventListener('click', hide);
		document.addEventListener('keydown', function (event) {
			if (event.key === 'Escape' && !light.hidden) {
				hide();
			}
		});
	}
})();
</script>
</c:if>
</body>
</html>
