<%-- 계정의 내 로그인 기록 (JM-114 넷째 조각): 최근 50줄과 다른 기기 모두 로그아웃 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>로그인 기록 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/me/account">← 마이페이지</a>
		<h1>로그인 기록</h1>
	</header>

	<div class="narrow member-page">
		<c:if test="${not empty loginsNotice}"><p class="notice" role="status"><c:out value="${loginsNotice}" /></p></c:if>
		<p class="code-sent">지금 로그인해 있는 곳: <strong>${aliveLogins}곳</strong> (이 브라우저 포함)</p>
		<c:if test="${aliveLogins > 1}">
			<form action="/me/account/logins/others" method="post" data-wait="끊는 중…">
				<input type="hidden" name="_csrf" value="${csrf}">
				<button type="submit" class="plain-button">다른 기기 모두 로그아웃</button>
			</form>
		</c:if>
		<p class="hint">모르는 기기나 지역이 보이면 비밀번호를 바꿔 주세요. 바꾸면 다른 기기는 모두 로그아웃돼요.</p>

		<ul class="login-records">
			<c:forEach var="record" items="${records}">
				<li>
					<div class="record-head">
						<span class="record-label${record.warn ? ' warn' : ''}"><c:out value="${record.label}" /></span>
						<span class="record-when">${record.when}</span>
					</div>
					<p class="record-meta">
						<span><c:out value="${record.device}" /></span>
						<span><c:out value="${record.sido}" /></span>
						<span><c:out value="${record.ip}" /></span>
					</p>
				</li>
			</c:forEach>
		</ul>
		<p class="hint">최근 50개까지 보여요.</p>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
