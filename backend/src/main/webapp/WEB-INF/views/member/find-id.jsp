<%-- 아이디 찾기 (JM-114): 이메일을 넣으면 그 이메일로 메일 한 통. 가입한 이메일이면 아이디를, 아니면 가입한 계정이 없다는 안내를 보낸다 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>아이디 찾기 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/login">← 로그인</a>
		<h1>아이디 찾기</h1>
	</header>

	<c:choose>
		<%-- 보낸 뒤: 가입한 이메일이든 아니든 같은 문구다 (어떤 이메일이 가입했는지 알아내지 못하게) --%>
		<c:when test="${not empty sentTo}">
			<div class="narrow member-page">
				<p class="code-sent"><strong><c:out value="${sentTo}" /></strong>로 메일을 보냈어요.</p>
				<p class="hint">가입한 이메일이면 아이디를, 아니면 가입한 계정이 없다는 안내를 보냈어요. 안 보이면 스팸함도 확인해 주세요. 그래도 안 오면 <a href="/feedback/new">피드백</a>으로 알려 주세요.</p>
				<p class="form-links"><a href="/login">로그인</a><a href="/find/id">다른 이메일로 찾기</a></p>
			</div>
		</c:when>
		<c:otherwise>
			<form:form modelAttribute="form" action="/find/id" method="post" cssClass="narrow member-page" data-wait="보내는 중…">
				<input type="hidden" name="_csrf" value="${csrf}">

				<label for="email">가입한 이메일</label>
				<form:input path="email" type="email" maxlength="254" autocomplete="email" autocapitalize="none" spellcheck="false" />
				<p class="hint">이 이메일로 아이디를 보내요.</p>
				<form:errors path="email" cssClass="error" element="p" />

				<button type="submit">아이디 받기</button>
				<p class="form-links">비밀번호가 기억나지 않나요? <a href="/find/password">비밀번호 찾기</a></p>
			</form:form>
		</c:otherwise>
	</c:choose>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
