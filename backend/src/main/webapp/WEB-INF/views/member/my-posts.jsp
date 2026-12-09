<%-- 마이페이지의 내 글 (JM-115): 내가 올린 글을 최신순 격자로. 공개 글과 나만 보기 글이 함께 나오고, 나만 보기 글은 사진 위에 "나만 보기" --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>내 글 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/" data-back>← 목록</a>
		<h1>마이페이지</h1>
		<a class="button" href="/posts/new">사진 올리기</a>
	</header>

	<c:set var="meTab" value="posts" />
	<%@ include file="/WEB-INF/views/member/me-tabs.jspf" %>

	<c:if test="${empty feed.posts}">
		<p class="empty">아직 올린 사진이 없어요.<br>로그인한 채 올린 사진이 여기에 모여요.</p>
	</c:if>

	<%-- 카드 격자: 피드와 같은 카드, 같은 칸 수 (posts/card.jspf, app.css의 .feed) --%>
	<div class="feed">
		<c:forEach var="post" items="${feed.posts}">
			<%@ include file="/WEB-INF/views/posts/card.jspf" %>
		</c:forEach>
	</div>

	<c:set var="nav" value="${feed.nav}" />
	<%@ include file="/WEB-INF/views/common/pager.jspf" %>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
</body>
</html>
