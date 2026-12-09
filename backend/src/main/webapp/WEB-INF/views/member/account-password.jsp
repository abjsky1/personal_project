<%-- 계정의 비밀번호 바꾸기 (JM-114 넷째 조각): 지금 비밀번호와 새 비밀번호. 바꾸면 이 브라우저만 남기고 다른 기기는 로그아웃 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>비밀번호 바꾸기 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/me/account">← 마이페이지</a>
		<h1>비밀번호 바꾸기</h1>
	</header>

	<form:form modelAttribute="form" action="/me/account/password" method="post" cssClass="narrow member-page" data-wait="바꾸는 중…">
		<input type="hidden" name="_csrf" value="${csrf}">

		<label for="currentPassword">지금 비밀번호</label>
		<form:password path="currentPassword" maxlength="64" autocomplete="current-password" />
		<form:errors path="currentPassword" cssClass="error" element="p" />

		<label for="password">새 비밀번호</label>
		<form:password path="password" maxlength="64" autocomplete="new-password" />
		<p class="hint">8자 이상</p>
		<form:errors path="password" cssClass="error" element="p" />
		<form:errors path="passwordFits" cssClass="error" element="p" />

		<label for="passwordAgain">새 비밀번호 확인</label>
		<form:password path="passwordAgain" maxlength="64" autocomplete="new-password" />
		<form:errors path="passwordSame" cssClass="error" element="p" />

		<p class="hint">바꾸면 이 브라우저만 남기고, 이 계정으로 로그인해 둔 다른 기기는 모두 로그아웃돼요.</p>
		<button type="submit">비밀번호 바꾸기</button>
		<p class="form-links"><a href="/find/password">지금 비밀번호를 모르겠어요</a></p>
	</form:form>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
