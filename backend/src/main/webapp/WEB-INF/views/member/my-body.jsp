<%-- 마이페이지의 몸 (JM-116, 기획서 20.3, 20.10의 6, 20.11): 몸 정보를 넣은 만큼 하루 권장량이 나온다 (필수 칸 없음). 목표는 JM-117.
     ${myTarget}: MyTarget (권장량과 한 줄 안내), ${bodyForm}: 칸의 값, ${hasBody}: 저장한 몸 정보가 있는지 (없으면 동의 칸을 보인다) --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>몸 정보 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>마이페이지</h1>
	</header>

	<c:set var="meTab" value="body" />
	<%@ include file="/WEB-INF/views/member/me-tabs.jspf" %>

	<div class="narrow member-page">
		<c:if test="${not empty bodyNotice}"><p class="notice" role="status"><c:out value="${bodyNotice}" /></p></c:if>

		<%-- 지금의 하루 권장량: 단계 1은 섭취기준 표의 값, 단계 2는 내 키와 몸무게를 넣은 식 (Kdri2025) --%>
		<section class="body-target" aria-label="하루 권장량">
			<c:set var="target" value="${myTarget.target}" />
			<c:choose>
				<c:when test="${not empty target}">
					<p class="body-target-kcal">하루 <strong><fmt:formatNumber value="${target.kcal}" /></strong> kcal<c:if test="${target.goal != 'MAINTAIN'}"> <span class="body-goal">${target.goal.label}</span></c:if></p>
					<ul class="body-target-list">
						<li>단백질 ${target.proteinG} g 이상, 탄수화물 ${target.carbsMinG} g 이상</li>
						<li>에너지 비율: 탄수화물 ${target.carbsFrom} ~ ${target.carbsTo}%, 단백질 ${target.proteinFrom} ~ ${target.proteinTo}%, 지방 ${target.fatFrom} ~ ${target.fatTo}%</li>
					</ul>
					<c:choose>
						<c:when test="${target.basis == 'TABLE'}">
							<p class="hint">2025 한국인 영양소 섭취기준 표의 값이에요 (${target.ageBand} ${target.sex.label}의 기준 키와 몸무게, ${target.level.label}).</p>
						</c:when>
						<c:otherwise>
							<p class="hint">2025 한국인 영양소 섭취기준의 식에 내 나이, 키, 몸무게와 활동(${target.level.label})을 넣었어요. 섭취기준처럼 100 kcal 단위로 버려요.<c:if test="${target.goal == 'MAINTAIN'}"> 단백질은 몸무게 1 kg에 0.9125 g이에요.</c:if></p>
						</c:otherwise>
					</c:choose>
					<%-- 목표를 어떻게 넣었는지 (JM-117, GoalRule): 줄인 칼로리, 단백질의 기준, 막았으면 그 까닭 --%>
					<c:if test="${not empty myTarget.goalNotes}">
						<ul class="body-goal-notes">
							<c:forEach var="note" items="${myTarget.goalNotes}"><li><c:out value="${note}" /></li></c:forEach>
						</ul>
					</c:if>
				</c:when>
				<c:otherwise>
					<p class="body-target-kcal">아직 권장량이 없어요</p>
				</c:otherwise>
			</c:choose>
			<c:if test="${not empty myTarget.hint}"><p class="hint body-next"><c:out value="${myTarget.hint}" /></p></c:if>
			<p class="hint">건강한 성인의 기준이며, 의료나 영양 상담을 대신하지 않아요. 임신 중이거나 수유 중, 질환으로 식사를 조절하고 있다면 이 값을 쓰지 말아 주세요.</p>
		</section>

		<form:form modelAttribute="bodyForm" action="/me/body" method="post" class="body-form" data-wait="저장하는 중…">
			<input type="hidden" name="_csrf" value="${csrf}">
			<form:errors cssClass="error" element="p" />

			<h2>몸 정보</h2>
			<p class="hint">모든 칸을 비워 둘 수 있어요. 넣은 만큼 권장량이 맞춰져요. 나만 보고, 다른 회원에게도 운영자 화면에도 나오지 않아요.</p>

			<fieldset class="choice">
				<legend>성별</legend>
				<label class="checkbox"><form:radiobutton path="sex" value="MALE" /> 남자</label>
				<label class="checkbox"><form:radiobutton path="sex" value="FEMALE" /> 여자</label>
			</fieldset>
			<form:errors path="sex" cssClass="error" element="p" />

			<label for="birthYear">출생 연도</label>
			<form:input path="birthYear" inputmode="numeric" maxlength="4" placeholder="예: 1990" autocomplete="bday-year" />
			<p class="hint">${yearFrom} ~ ${yearTo}. 섭취기준의 연령 구간을 고르는 데만 써요. 권장량은 ${adultAge}세 이상부터 나와요.</p>
			<form:errors path="birthYear" cssClass="error" element="p" />

			<div class="body-pair">
				<div>
					<label for="heightCm">키 (cm)</label>
					<form:input path="heightCm" inputmode="decimal" maxlength="5" placeholder="예: 170.5" />
				</div>
				<div>
					<label for="weightKg">몸무게 (kg)</label>
					<form:input path="weightKg" inputmode="decimal" maxlength="5" placeholder="예: 65.2" />
				</div>
			</div>
			<form:errors path="heightCm" cssClass="error" element="p" />
			<form:errors path="weightKg" cssClass="error" element="p" />

			<%-- 활동 질문 (영양 기준 자료 4절): 앞의 둘로 섭취기준의 활동 단계 넷 가운데 하나를 고른다. 답하지 않으면 기본인 저활동적 --%>
			<h2>활동</h2>
			<fieldset class="choice choice-column">
				<legend>하루를 어떻게 보내나요</legend>
				<c:forEach var="style" items="${workStyles}">
					<label class="checkbox"><form:radiobutton path="workStyle" value="${style}" /> ${style.label}</label>
				</c:forEach>
			</fieldset>
			<form:errors path="workStyle" cssClass="error" element="p" />
			<fieldset class="choice choice-column">
				<legend>빠르게 걷기 이상의 운동</legend>
				<c:forEach var="band" items="${exerciseBands}">
					<label class="checkbox"><form:radiobutton path="exerciseBand" value="${band}" /> ${band.label}</label>
				</c:forEach>
			</fieldset>
			<form:errors path="exerciseBand" cssClass="error" element="p" />
			<fieldset class="choice">
				<legend>근력운동을 주 2회 이상 하나요</legend>
				<label class="checkbox"><form:radiobutton path="strengthTraining" value="YES" /> 네</label>
				<label class="checkbox"><form:radiobutton path="strengthTraining" value="NO" /> 아니요</label>
			</fieldset>
			<p class="hint">근력운동은 칼로리에는 쓰지 않고, 목표가 근육 늘리기나 감량일 때 단백질에 써요.</p>
			<form:errors path="strengthTraining" cssClass="error" element="p" />

			<%-- 목표 (JM-117, 영양 기준 자료 5절): 고르지 않으면 건강 유지. 키와 몸무게가 있어야 숫자에 넣는다 --%>
			<h2>목표</h2>
			<fieldset class="choice choice-column">
				<legend>무엇을 바라나요</legend>
				<c:forEach var="goal" items="${goals}">
					<label class="checkbox"><form:radiobutton path="goal" value="${goal}" /> ${goal.label}</label>
				</c:forEach>
			</fieldset>
			<p class="hint">고르지 않으면 건강 유지예요. 감량은 하루 500 kcal를 덜고(1,200 kcal 아래로는 줄이지 않아요), 근육 늘리기는 칼로리는 그대로 두고 단백질을 늘려요. 키와 몸무게를 넣어야 반영돼요.</p>
			<form:errors path="goal" cssClass="error" element="p" />

			<%-- 몸 정보는 건강에 관한 정보라서 처음 저장할 때 따로 동의를 받는다 (기획서 20.11, consented_at) --%>
			<c:choose>
				<c:when test="${not hasBody}">
					<label class="checkbox body-consent"><form:checkbox path="consent" /> 몸 정보(성별, 출생 연도, 키, 몸무게, 활동, 목표)를 내 하루 권장량을 계산하는 데 쓰는 것에 동의해요. (필수)</label>
					<p class="hint">찍먹 서버에만 저장하고 AI에는 보내지 않아요. 아래의 "몸 정보 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).</p>
					<form:errors path="consent" cssClass="error" element="p" />
				</c:when>
				<c:otherwise>
					<p class="hint">${consentedOn}에 몸 정보에 동의했어요.</p>
				</c:otherwise>
			</c:choose>
			<button type="submit">저장</button>
		</form:form>

		<c:if test="${hasBody}">
			<form action="/me/body/delete" method="post" class="account-section body-delete" data-wait="지우는 중…">
				<input type="hidden" name="_csrf" value="${csrf}">
				<h2>몸 정보 지우기</h2>
				<p class="hint">넣은 몸 정보를 모두 바로 지워요. 동의를 거두는 것과 같아요. 올린 글과 내 기록은 그대로 남아요.</p>
				<button type="submit" class="plain-button">몸 정보 지우기</button>
			</form>
		</c:if>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
