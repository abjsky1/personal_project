<%-- 마이페이지의 몸 (JM-116, 기획서 20.3, 20.10의 6, 7, 20.11): 몸 정보를 넣은 만큼 하루 권장량이 나온다 (필수 칸 없음). 목표는 JM-117.
     ${myTarget}: MyTarget (권장량과 한 줄 안내), ${bodyForm}: 칸의 값, ${hasBody}: 저장한 몸 정보가 있는지 (없으면 동의 칸을 보인다)
     체성분 (JM-118): ${compTarget}: 체성분 기준 하루 칼로리 (없으면 null), ${compChart}: 변화 그래프 (측정이 둘 이상일 때), ${compRows}: 측정 목록 (최근부터) --%>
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
							<%-- 체중은 몸 정보와 체성분 측정 가운데 더 최근의 것 (JM-118, 기획서 20.3) --%>
							<c:if test="${not empty bodyBasis.weightComp}"><p class="hint body-weight-from">몸무게는 ${bodyBasis.weightDay()} 체성분 측정의 ${bodyBasis.weightComp.weightKg} kg을 넣었어요.<c:choose><c:when test="${empty bodyBasis.bodyWeight}"> 몸 정보에 몸무게가 없어서예요.</c:when><c:otherwise> 몸 정보에 넣은 몸무게(${bodyBasis.bodyWeight} kg)보다 최근이라서예요.</c:otherwise></c:choose></p></c:if>
						</c:otherwise>
					</c:choose>
					<%-- 목표를 어떻게 넣었는지 (JM-117, GoalRule): 줄인 칼로리, 단백질의 기준, 막았으면 그 까닭 --%>
					<c:if test="${not empty myTarget.goalNotes}">
						<ul class="body-goal-notes">
							<c:forEach var="note" items="${myTarget.goalNotes}"><li><c:out value="${note}" /></li></c:forEach>
						</ul>
					</c:if>
					<%-- 체성분 기준 둘째 줄 (JM-118, 영양 기준 자료 6절): 기초대사량 × 활동 단계의 PAL. 섭취기준의 값이 기준이고 이 값은 참고 --%>
					<c:if test="${not empty compTarget}">
						<div class="body-comp-target">
							<p class="body-comp-kcal">체성분 기준 하루 <strong><fmt:formatNumber value="${compTarget.kcal}" /></strong> kcal</p>
							<p class="hint">${compTarget.measuredLabel()} 측정의 기초대사량 <fmt:formatNumber value="${compTarget.bmrKcal}" /> kcal<c:choose><c:when test="${compTarget.bmrFromSheet}">(결과지의 값)</c:when><c:otherwise>(제지방량 ${compTarget.fatFreeMassKg} kg으로 구함)</c:otherwise></c:choose>에 활동(${compTarget.levelLabel})의 PAL ${compTarget.pal}를 곱했어요.<c:if test="${compTarget.reducedKcal() > 0}"> 감량으로 <fmt:formatNumber value="${compTarget.reducedKcal()}" /> kcal를 줄였어요.</c:if> 근육이 많으면 높게, 체지방이 많으면 낮게 나와요. 위의 권장량이 기준이고, 이 값은 내 체성분으로 본 참고 값이에요.</p>
						</div>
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
			<%-- 측정의 체중을 쓰는 동안: 몸무게 칸을 바꿔 저장해야 칸의 값으로 돌아간다 (목표만 바꿔 저장하면 그대로) --%>
			<c:if test="${not empty bodyBasis.weightComp}"><p class="hint">권장량에는 더 최근인 ${bodyBasis.weightDay()} 체성분 측정의 체중(${bodyBasis.weightComp.weightKg} kg)을 넣고 있어요. 몸무게를 새로 넣어 저장하면 그 값을 써요.</p></c:if>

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

		<%-- 체성분 (JM-118, 기획서 20.10의 7): 변화 그래프, 측정 목록 (줄을 누르면 모든 칸 보기, 고치기, 지우기), 직접 입력, 모두 지우기.
		     결과지 사진으로 넣기 (JM-119): 회원번호를 가린 사진을 AI가 읽고, 회원이 확인 화면에서 고쳐 저장한다 --%>
		<section class="account-section body-comps" id="body-comps" aria-labelledby="body-comps-title">
			<h2 id="body-comps-title">체성분</h2>
			<c:if test="${not empty compNotice}"><p class="notice" role="status"><c:out value="${compNotice}" /></p></c:if>
			<p class="hint">인바디 같은 체성분 결과지의 값을 넣으면 변화를 보고, 체성분 기준 하루 칼로리를 함께 볼 수 있어요. 나만 봐요. 결과지 사진으로 넣을 때만 회원번호를 가린 사진을 AI가 읽어요.</p>
			<p class="comp-add">
				<a class="button" href="/me/body/compositions/photo">결과지 사진으로 넣기</a>
				<a class="button plain-button" href="/me/body/compositions/new">직접 입력</a>
			</p>

			<%-- 변화 그래프: 체중, 골격근량, 체지방률을 작은 그래프 셋으로 (단위가 달라 한 그래프에 겹치지 않는다). 점에 마우스를 올리면 날짜와 값 --%>
			<c:if test="${not empty compChart}">
				<div class="comp-charts" aria-label="체성분 변화 (최근 측정 8번까지)">
					<c:forEach var="series" items="${compChart.series}">
						<figure class="comp-chart">
							<figcaption><span>${series.name}</span> <strong>${series.latest}</strong> <small>${series.change}</small></figcaption>
							<div class="comp-plot">
								<svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true"><polyline points="${series.line}" /></svg>
								<c:forEach var="dot" items="${series.dots}">
									<span class="comp-dot" style="left: ${dot.x}%; top: ${dot.y}%" title="${dot.label}"></span>
								</c:forEach>
							</div>
						</figure>
					</c:forEach>
					<p class="comp-axis"><span>${compChart.firstDay}</span><span>${compChart.lastDay}</span></p>
				</div>
			</c:if>

			<c:choose>
				<c:when test="${not empty compRows}">
					<ul class="comp-rows">
						<c:forEach var="row" items="${compRows}">
							<li>
								<a href="/me/body/compositions/${row.id}">
									<span class="comp-row-head">
										<strong>${row.day}</strong><c:if test="${not empty row.time}"> ${row.time}</c:if>
										<c:if test="${not empty row.device}"> <span class="comp-row-device"><c:out value="${row.device}" /></span></c:if>
										<span class="comp-row-source">${row.source}</span>
										<c:if test="${row.flagged}"><span class="comp-flag-tag">확인</span></c:if>
									</span>
									<span class="comp-row-values">체중 ${empty row.weight ? '-' : row.weight.concat(' kg')}, 골격근량 ${empty row.muscle ? '-' : row.muscle.concat(' kg')}, 체지방률 ${empty row.fatPct ? '-' : row.fatPct.concat('%')}</span>
								</a>
							</li>
						</c:forEach>
					</ul>
					<%-- 위의 권장량이 없으면 그 까닭은 위 상자에 있다. 체성분 기준만 없으면 넣을 칸이 없어서거나, 식의 값이 하루 800 kcal 이하라서다 --%>
					<c:if test="${empty myTarget.target}"><p class="hint">위의 하루 권장량이 나오면 체성분 기준 하루 칼로리도 함께 보여 드려요.</p></c:if>
					<c:if test="${not empty myTarget.target and empty compTarget and not hasCompBase}"><p class="hint">제지방량이나 기초대사량(또는 체중과 체지방률)을 넣으면 체성분 기준 하루 칼로리가 나와요.</p></c:if>
					<c:if test="${not empty myTarget.target and empty compTarget and hasCompBase}"><p class="hint">최근 측정으로 구한 체성분 기준이 하루 800 kcal 이하라서 보여 드리지 않아요. 결과지의 값을 한 번 더 확인해 주세요.</p></c:if>
				</c:when>
				<c:otherwise>
					<p class="hint">아직 넣은 측정이 없어요.</p>
				</c:otherwise>
			</c:choose>

			<c:if test="${not empty compRows}">
				<form action="/me/body/compositions/delete-all" method="post" class="comp-delete-all" data-wait="지우는 중…">
					<input type="hidden" name="_csrf" value="${csrf}">
					<label class="checkbox"><input type="checkbox" name="confirm" value="true" required> 체성분 측정 ${compRows.size()}개를 모두 지울게요 (동의를 거두는 것과 같아요)</label>
					<button type="submit" class="plain-button">체성분 모두 지우기</button>
				</form>
			</c:if>
		</section>

		<c:if test="${hasBody}">
			<form action="/me/body/delete" method="post" class="account-section body-delete" data-wait="지우는 중…">
				<input type="hidden" name="_csrf" value="${csrf}">
				<h2>몸 정보 지우기</h2>
				<p class="hint">넣은 몸 정보를 모두 바로 지워요. 동의를 거두는 것과 같아요. 올린 글과 내 기록은 그대로 남아요.<c:if test="${not empty compRows}"> 체성분 측정은 따로 동의했으니 위의 "체성분 모두 지우기"로 따로 지워요.</c:if></p>
				<button type="submit" class="plain-button">몸 정보 지우기</button>
			</form>
		</c:if>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
