<%-- 마이페이지의 내 기록 (JM-51, 기획서 20.5, 20.10의 5): 하루에 먹은 내 글을 끼니별로 묶고 칼로리와 탄단지를 더한다.
     ${day}: MyDay (PostService.getMyDay). 날짜는 하루씩 앞뒤로 옮긴다. 목표와 권장량은 몸 정보(JM-116)부터 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>내 기록 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>마이페이지</h1>
		<a class="button" href="/posts/new">사진 올리기</a>
	</header>

	<c:set var="meTab" value="days" />
	<%@ include file="/WEB-INF/views/member/me-tabs.jspf" %>

	<%-- 날짜 옮기기: 왼쪽에 전날, 가운데에 보는 날, 오른쪽에 다음 날 (오늘이면 다음 날이 없다) --%>
	<nav class="day-nav" aria-label="날짜">
		<a href="/me/days?date=${day.previousDay}">← 전날</a>
		<strong><c:out value="${day.dayLabel}" /><c:if test="${day.today}"> 오늘</c:if></strong>
		<c:choose>
			<c:when test="${not empty day.nextDay}"><a href="/me/days?date=${day.nextDay}">다음 날 →</a></c:when>
			<c:otherwise><span class="day-nav-end" aria-hidden="true">다음 날 →</span></c:otherwise>
		</c:choose>
	</nav>
	<c:if test="${not day.today}">
		<p class="day-today"><a href="/me/days">오늘로</a></p>
	</c:if>

	<c:choose>
		<%-- empty는 EL의 예약어라 day.empty처럼 이름으로 쓸 수 없다. 끼니 묶음 목록이 비었는지로 본다 --%>
		<c:when test="${empty day.meals}">
			<p class="empty">이날 먹은 기록이 없어요.<br>로그인한 채 사진을 올리면 먹은 날과 끼니로 여기에 모여요.</p>
		</c:when>
		<c:otherwise>
			<%-- 하루 합계: 칼로리, 그리고 탄단지의 g과 비율 --%>
			<section class="day-total" aria-label="하루 합계">
				<p class="day-kcal"><strong><fmt:formatNumber value="${day.totalKcal}" maxFractionDigits="0" /></strong> kcal</p>
				<ul class="day-macros">
					<li><span>탄수화물</span><strong><fmt:formatNumber value="${day.carbsG}" maxFractionDigits="0" /> g</strong><span class="day-pct">${day.carbsPercent}%</span></li>
					<li><span>단백질</span><strong><fmt:formatNumber value="${day.proteinG}" maxFractionDigits="0" /> g</strong><span class="day-pct">${day.proteinPercent}%</span></li>
					<li><span>지방</span><strong><fmt:formatNumber value="${day.fatG}" maxFractionDigits="0" /> g</strong><span class="day-pct">${day.fatPercent}%</span></li>
				</ul>
				<c:if test="${day.aiCount > 0}">
					<p class="hint">AI 값 ${day.aiCount}개 포함. 확정하지 않은 글은 AI의 첫 답으로 더했어요.</p>
				</c:if>
				<c:if test="${day.uncountedCount > 0}">
					<p class="hint">계산에 넣지 못한 글 ${day.uncountedCount}개 (분석 중이거나 음식으로 보지 않은 글)</p>
				</c:if>
				<p class="hint">비율은 탄단지를 에너지(1 g에 4, 4, 9 kcal)로 바꿔 낸 것이라 칼로리 합계와 조금 다를 수 있어요.</p>
			</section>

			<%-- 끼니별 묶음: 글이 있는 끼니만, 아침, 점심, 저녁, 야식, 간식 차례. 글을 누르면 글 화면 (끼니와 날짜는 거기서 고친다) --%>
			<c:forEach var="group" items="${day.meals}">
				<section class="day-meal">
					<h2><c:out value="${group.meal.label}" /> <span class="day-meal-kcal"><fmt:formatNumber value="${group.kcal}" maxFractionDigits="0" /> kcal</span></h2>
					<ul class="day-items">
						<c:forEach var="item" items="${group.items}">
							<li>
								<a href="/posts/${item.postId}">
									<c:choose>
										<c:when test="${item.photoHeld}"><span class="day-thumb day-thumb-held">검토 중</span></c:when>
										<c:otherwise><img class="day-thumb" src="${item.thumbnailUrl}" alt="음식 사진" loading="lazy"></c:otherwise>
									</c:choose>
									<span class="day-item-text">
										<c:choose>
											<c:when test="${not empty item.kcal}">
												<strong><fmt:formatNumber value="${item.kcal}" maxFractionDigits="0" /> kcal</strong>
												<%-- 꼬리표: 확정한 값이면 초록 REAL, AI의 첫 답이면 회색 AI (글 화면의 분석 표와 같은 모양) --%>
												<span class="tag<c:if test="${item.shownBy == 'REAL'}"> real</c:if>">${item.shownBy}</span>
											</c:when>
											<c:otherwise><span class="day-note"><c:out value="${item.note}" /></span></c:otherwise>
										</c:choose>
										<c:if test="${item.privatePost}"><span class="private-tag">나만 보기</span></c:if>
									</span>
								</a>
							</li>
						</c:forEach>
					</ul>
				</section>
			</c:forEach>
			<p class="hint">끼니와 먹은 날은 글 화면의 "끼니와 날짜"에서 고쳐요. 여럿이 함께 먹은 상은 올릴 때 "AI가 낸 후보를 보고 내가 확정할게요"를 골라 내 몫의 양으로 확정해 주세요.</p>
		</c:otherwise>
	</c:choose>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
</body>
</html>
