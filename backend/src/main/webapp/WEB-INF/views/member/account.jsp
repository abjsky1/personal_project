<%-- 마이페이지의 계정 (JM-114): 닉네임, 휴대폰 번호, 비밀번호 바꾸기와 로그인 기록으로 가는 길, 로그아웃, 탈퇴. 내 글 탭은 JM-115 (member/my-posts.jsp) --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>마이페이지 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>마이페이지</h1>
	</header>

	<c:set var="meTab" value="account" />
	<%@ include file="/WEB-INF/views/member/me-tabs.jspf" %>

	<div class="narrow member-page">
		<%-- 닉네임이나 번호를 바꾸고 온 때, 비밀번호 찾기에서 새 비밀번호를 정하고 온 때 --%>
		<c:if test="${not empty accountNotice}"><p class="notice" role="status"><c:out value="${accountNotice}" /></p></c:if>
		<p class="account-name"><strong><c:out value="${loginMember.nickname}" /></strong> 님</p>

		<section class="account-section">
			<h2>닉네임</h2>
			<form:form modelAttribute="nicknameForm" action="/me/account/nickname" method="post" data-wait="바꾸는 중…">
				<input type="hidden" name="_csrf" value="${csrf}">
				<label for="nickname" class="sr-only">닉네임</label>
				<form:input path="nickname" maxlength="20" autocomplete="nickname" />
				<c:choose>
					<c:when test="${not empty nextNickname}"><p class="hint">${nextNickname}부터 다시 바꿀 수 있어요.</p></c:when>
					<c:otherwise><p class="hint">하루에 한 번 바꿀 수 있어요.</p></c:otherwise>
				</c:choose>
				<form:errors path="nickname" cssClass="error" element="p" />
				<button type="submit">닉네임 바꾸기</button>
			</form:form>
		</section>

		<section class="account-section">
			<h2>휴대폰 번호 <span class="optional">(선택)</span></h2>
			<form:form modelAttribute="phoneForm" action="/me/account/phone" method="post" data-wait="저장하는 중…">
				<input type="hidden" name="_csrf" value="${csrf}">
				<label for="phone" class="sr-only">휴대폰 번호</label>
				<form:input path="phone" type="tel" maxlength="20" autocomplete="tel-national" placeholder="010-1234-5678" />
				<p class="hint">남에게 보이지 않아요. 비워서 저장하면 지워요.</p>
				<form:errors path="phone" cssClass="error" element="p" />
				<form:errors path="phoneValid" cssClass="error" element="p" />
				<button type="submit" class="plain-button">번호 저장</button>
			</form:form>
		</section>

		<section class="account-section">
			<h2>알림</h2>
			<ul class="account-links">
				<li><a href="/me/account/reminders">끼니 알림</a></li>
			</ul>
		</section>

		<section class="account-section">
			<h2>보안</h2>
			<ul class="account-links">
				<li><a href="/me/account/password">비밀번호 바꾸기</a></li>
				<li><a href="/me/account/logins">로그인 기록</a></li>
			</ul>
		</section>

		<form action="/logout" method="post" class="account-section">
			<input type="hidden" name="_csrf" value="${csrf}">
			<button type="submit" class="plain-button">로그아웃</button>
		</form>
		<p class="form-links"><a href="/me/account/withdraw" class="quiet-link">탈퇴</a></p>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
<%@ include file="/WEB-INF/views/member/wait-script.jspf" %>
</body>
</html>
