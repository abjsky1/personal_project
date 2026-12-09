<%-- 비밀번호 찾기의 둘째 화면 (JM-114): 이메일로 온 6자리 코드 넣기 (signup-code.jsp와 같은 모양) --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>코드 확인 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/find/password">← 비밀번호 찾기</a>
		<h1>코드 확인</h1>
	</header>

	<div class="narrow member-page">
		<%-- 아이디와 이메일이 맞지 않아도 같은 문구다 (그때는 코드 대신 맞는 계정이 없다는 메일이 간다) --%>
		<p class="code-sent"><strong><c:out value="${email}" /></strong>로 메일을 보냈어요.</p>
		<p class="hint">아이디와 이메일이 맞으면 6자리 코드가, 아니면 맞는 계정이 없다는 안내가 가요. 코드는 10분 안에 넣어 주세요. 안 보이면 스팸함도 확인해 주세요. 그래도 안 오면 <a href="/feedback/new">피드백</a>으로 알려 주세요.</p>
		<c:if test="${not empty codeNotice}"><p class="notice" role="status"><c:out value="${codeNotice}" /></p></c:if>

		<form action="/find/password/code" method="post" data-wait="확인하는 중…">
			<input type="hidden" name="_csrf" value="${csrf}">
			<label for="code">코드</label>
			<input type="text" id="code" name="code" class="code-input" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" autocomplete="one-time-code" title="숫자 6자리" required autofocus>
			<c:if test="${not empty codeError}"><p class="error" role="alert"><c:out value="${codeError}" /></p></c:if>
			<button type="submit">확인</button>
		</form>

		<form action="/find/password/code/resend" method="post" class="resend" data-wait="보내는 중…">
			<input type="hidden" name="_csrf" value="${csrf}">
			<button type="submit" class="link-button">코드 다시 받기</button>
		</form>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
