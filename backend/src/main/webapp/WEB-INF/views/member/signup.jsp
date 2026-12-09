<%-- 가입 화면 (JM-114): 아이디, 이메일, 비밀번호, 닉네임, 만 14세 이상 확인 → 이메일로 6자리 코드 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>회원가입 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>회원가입</h1>
	</header>

	<form:form modelAttribute="form" action="/signup" method="post" cssClass="narrow member-page" data-wait="보내는 중…">
		<%-- 다른 사이트가 몰래 보낸 form을 막는 값 (MemberPageInterceptor) --%>
		<input type="hidden" name="_csrf" value="${csrf}">

		<%-- 사진 올리기는 가입 없이 된다는 것을 먼저 알린다 (기획서 20.6) --%>
		<p class="hint">사진 올리기와 댓글은 가입하지 않아도 할 수 있어요.</p>
		<c:if test="${not empty signupError}"><p class="error" role="alert"><c:out value="${signupError}" /></p></c:if>

		<%-- autocomplete: 브라우저의 비밀번호 저장이 어느 칸인지 알게 한다 / autocapitalize="none": 휴대폰이 첫 글자를 대문자로 바꾸지 않게 --%>
		<label for="loginId">아이디</label>
		<form:input path="loginId" maxlength="20" autocomplete="username" autocapitalize="none" spellcheck="false" />
		<p class="hint">로그인할 때만 써요. 영문 소문자와 숫자 4~20자이고, 다른 사람에게 보이지 않아요.</p>
		<form:errors path="loginId" cssClass="error" element="p" />

		<label for="email">이메일</label>
		<form:input path="email" type="email" maxlength="254" autocomplete="email" autocapitalize="none" spellcheck="false" />
		<p class="hint">6자리 코드를 보내요. 아이디나 비밀번호를 찾을 때도 써요.</p>
		<form:errors path="email" cssClass="error" element="p" />

		<label for="password">비밀번호</label>
		<form:password path="password" maxlength="64" autocomplete="new-password" />
		<p class="hint">8자 이상</p>
		<form:errors path="password" cssClass="error" element="p" />
		<form:errors path="passwordFits" cssClass="error" element="p" />

		<label for="nickname">닉네임</label>
		<form:input path="nickname" maxlength="20" autocomplete="nickname" />
		<p class="hint">다른 사람에게 보이는 이름이에요.</p>
		<form:errors path="nickname" cssClass="error" element="p" />

		<label class="checkbox">
			<form:checkbox path="over14" />
			만 14세 이상이에요
		</label>
		<form:errors path="over14" cssClass="error" element="p" />

		<button type="submit">코드 받기</button>
		<p class="form-links">이미 가입했나요? <a href="/login">로그인</a></p>
	</form:form>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
