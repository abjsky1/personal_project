<%-- 비밀번호 찾기의 첫 화면 (JM-114): 아이디와 이메일 → 둘 다 맞으면 이메일로 6자리 코드 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>비밀번호 찾기 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/login">← 로그인</a>
		<h1>비밀번호 찾기</h1>
	</header>

	<form:form modelAttribute="form" action="/find/password" method="post" cssClass="narrow member-page" data-wait="보내는 중…">
		<input type="hidden" name="_csrf" value="${csrf}">

		<p class="hint">아이디와 가입한 이메일을 넣으면 그 이메일로 6자리 코드를 보내요. 코드를 넣고 새 비밀번호를 정해요.</p>
		<c:if test="${not empty findError}"><p class="error" role="alert"><c:out value="${findError}" /></p></c:if>

		<label for="loginId">아이디</label>
		<form:input path="loginId" maxlength="20" autocomplete="username" autocapitalize="none" spellcheck="false" />
		<form:errors path="loginId" cssClass="error" element="p" />

		<label for="email">가입한 이메일</label>
		<form:input path="email" type="email" maxlength="254" autocomplete="email" autocapitalize="none" spellcheck="false" />
		<form:errors path="email" cssClass="error" element="p" />

		<button type="submit">코드 받기</button>
		<p class="form-links">아이디가 기억나지 않나요? <a href="/find/id">아이디 찾기</a></p>
	</form:form>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
