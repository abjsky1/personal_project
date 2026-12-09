<%-- 로그인 화면 (JM-114) --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>로그인 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>로그인</h1>
	</header>

	<form:form modelAttribute="form" action="/login" method="post" cssClass="narrow member-page" data-wait="확인하는 중…">
		<input type="hidden" name="_csrf" value="${csrf}">
		<%-- 비밀번호 찾기를 이미 마친 찾기표로 다시 왔을 때의 안내 (FindAccountController) --%>
		<c:if test="${not empty loginNotice}"><p class="notice" role="status"><c:out value="${loginNotice}" /></p></c:if>

		<label for="loginId">아이디</label>
		<form:input path="loginId" maxlength="20" autocomplete="username" autocapitalize="none" spellcheck="false" />

		<label for="password">비밀번호</label>
		<form:password path="password" maxlength="64" autocomplete="current-password" />

		<label class="checkbox">
			<form:checkbox path="keep" />
			로그인 유지 (30일)
		</label>

		<c:if test="${not empty loginError}"><p class="error" role="alert"><c:out value="${loginError}" /></p></c:if>
		<button type="submit">로그인</button>
		<p class="form-links">처음이세요? <a href="/signup">회원가입</a></p>
		<p class="form-links"><a href="/find/id">아이디 찾기</a><a href="/find/password">비밀번호 찾기</a></p>
	</form:form>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
