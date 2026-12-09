<%-- 가입의 둘째 화면 (JM-114): 이메일로 온 6자리 코드 넣기 --%>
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
		<a href="/signup">← 회원가입</a>
		<h1>코드 확인</h1>
	</header>

	<div class="narrow member-page">
		<%-- 이미 가입한 이메일이어도 같은 문구다 (어떤 이메일이 가입했는지 알아내지 못하게) --%>
		<p class="code-sent"><strong><c:out value="${email}" /></strong>로 6자리 코드를 보냈어요.</p>
		<%-- 그래도 안 오는 경우: 예전에 반송된 주소라 SES 금지 목록에 있으면 SES가 보내지 않는다. 연락이 오면 운영자가 관리자 화면의 메일 쪽에서 확인하고
		     SES 콘솔의 금지 목록에서 뺀다 (기획서 20.7) --%>
		<p class="hint">10분 안에 넣어 주세요. 안 보이면 스팸함도 확인해 주세요. 그래도 안 오면 <a href="/feedback/new">피드백</a>으로 알려 주세요.</p>
		<c:if test="${not empty codeNotice}"><p class="notice" role="status"><c:out value="${codeNotice}" /></p></c:if>

		<form action="/signup/code" method="post" data-wait="확인하는 중…">
			<input type="hidden" name="_csrf" value="${csrf}">
			<label for="code">코드</label>
			<%-- inputmode="numeric": 휴대폰에서 숫자 자판 / one-time-code: 아이폰이 메일의 코드를 자판 위에 보여 준다 --%>
			<input type="text" id="code" name="code" class="code-input" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" autocomplete="one-time-code" title="숫자 6자리" required autofocus>
			<c:if test="${not empty codeError}"><p class="error" role="alert"><c:out value="${codeError}" /></p></c:if>
			<button type="submit">확인</button>
		</form>

		<form action="/signup/code/resend" method="post" class="resend" data-wait="보내는 중…">
			<input type="hidden" name="_csrf" value="${csrf}">
			<button type="submit" class="link-button">코드 다시 받기</button>
		</form>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
