<%-- 비밀번호 찾기의 셋째 화면 (JM-114): 코드를 맞힌 뒤 10분 안에 새 비밀번호 정하기 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>새 비밀번호 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/login">← 로그인</a>
		<h1>새 비밀번호</h1>
	</header>

	<form:form modelAttribute="form" action="/find/password/new" method="post" cssClass="narrow member-page" data-wait="바꾸는 중…">
		<input type="hidden" name="_csrf" value="${csrf}">

		<c:if test="${not empty loginId}">
			<p class="code-sent">아이디 <strong><c:out value="${loginId}" /></strong>의 새 비밀번호를 정해요.</p>
			<%-- 비밀번호 관리자가 어느 계정의 새 비밀번호인지 알게 하는 숨은 칸 (name이 없어서 보내지지 않는다) --%>
			<input type="text" id="username" value="<c:out value='${loginId}' />" autocomplete="username" hidden>
		</c:if>
		<p class="notice" role="status">코드를 확인했어요. 10분 안에 새 비밀번호를 정해 주세요.</p>

		<label for="password">새 비밀번호</label>
		<form:password path="password" maxlength="64" autocomplete="new-password" />
		<p class="hint">8자 이상</p>
		<form:errors path="password" cssClass="error" element="p" />
		<form:errors path="passwordFits" cssClass="error" element="p" />

		<label for="passwordAgain">새 비밀번호 확인</label>
		<form:password path="passwordAgain" maxlength="64" autocomplete="new-password" />
		<form:errors path="passwordSame" cssClass="error" element="p" />

		<label class="checkbox">
			<form:checkbox path="keep" />
			로그인 유지 (30일)
		</label>

		<p class="hint">바꾸면 이 계정으로 로그인해 둔 다른 기기는 모두 로그아웃돼요.</p>
		<button type="submit">비밀번호 바꾸기</button>
	</form:form>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
