<%-- 마이페이지의 계정 (JM-114): 지금은 닉네임과 로그아웃만. 닉네임 바꾸기와 탈퇴는 다음 조각, 내 글 같은 다른 탭은 JM-115부터 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>마이페이지 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>마이페이지</h1>
	</header>

	<div class="narrow member-page">
		<%-- 비밀번호 찾기에서 새 비밀번호를 정하고 온 때 --%>
		<c:if test="${not empty accountNotice}"><p class="notice" role="status"><c:out value="${accountNotice}" /></p></c:if>
		<p class="account-name"><strong><c:out value="${loginMember.nickname}" /></strong> 님</p>
		<form action="/logout" method="post">
			<input type="hidden" name="_csrf" value="${csrf}">
			<button type="submit" class="plain-button">로그아웃</button>
		</form>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
</body>
</html>
