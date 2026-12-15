<%-- 탈퇴 (JM-114 넷째 조각): 지워지는 것과 남는 것을 한 번 더 보여 주고 비밀번호를 묻는다 (운영자 결정 12-07)
     목록은 앱의 탈퇴 화면(JM-154)과 같은 글자다 (앱 테스트가 이 파일과 견준다). 체성분 측정(JM-118)과 끼니 알림(JM-120)은 12-15 JM-154에서 더했다
     (AccountService.deleteMember가 둘 다 지우는데 목록에 없었다) --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>탈퇴 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/me/account">← 마이페이지</a>
		<h1>탈퇴</h1>
	</header>

	<form:form modelAttribute="form" action="/me/account/withdraw" method="post" cssClass="narrow member-page" data-wait="탈퇴하는 중…">
		<input type="hidden" name="_csrf" value="${csrf}">

		<p class="code-sent"><strong>바로 지워져요</strong></p>
		<ul class="withdraw-list">
			<li>아이디, 이메일, 닉네임, 휴대폰 번호, 비밀번호</li>
			<li>모든 기기의 로그인</li>
			<li>몸 정보 (성별, 출생 연도, 키, 몸무게, 활동)와 체성분 측정</li>
			<li>끼니 알림 (설정, 알림을 받는 기기, 보낸 기록)</li>
			<li>로그인하고 올린 나만 보기 글</li>
			<li>로그인하고 올린 글의 위치 정보</li>
		</ul>
		<p class="code-sent account-section"><strong>남아요</strong></p>
		<ul class="withdraw-list">
			<li>로그인하고 올린 공개 글, 단 댓글, 남긴 피드백 (탈퇴한 뒤에는 고치거나 지울 수 없어요. 지우려면 탈퇴 전에 지워 주세요)</li>
			<li>비밀번호로 올린 글, 댓글, 피드백 (지금처럼 비밀번호로 고치고 지울 수 있어요)</li>
			<li>가입과 로그인 기록 (때, IP, 기기)</li>
		</ul>
		<p class="hint">탈퇴하면 이 아이디, 이메일, 닉네임은 다른 사람도 가입에 쓸 수 있어요.</p>

		<label for="password">비밀번호</label>
		<form:password path="password" maxlength="64" autocomplete="current-password" />
		<form:errors path="password" cssClass="error" element="p" />

		<button type="submit" class="danger">탈퇴하기</button>
		<p class="form-links"><a href="/find/password">비밀번호를 모르겠어요</a></p>
	</form:form>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
