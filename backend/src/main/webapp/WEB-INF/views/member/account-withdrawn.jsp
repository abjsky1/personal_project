<%-- 탈퇴를 마친 화면 (JM-114 넷째 조각). 탈퇴한 바로 뒤에만 보인다 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>탈퇴했어요 - 찍먹</title>
<meta name="robots" content="noindex">
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/">← 목록</a>
		<h1>탈퇴했어요</h1>
	</header>

	<div class="narrow member-page">
		<p class="notice" role="status">탈퇴를 마쳤어요. 그동안 찍먹을 써 주셔서 고마워요.</p>
		<p class="hint">가입하지 않아도 지금처럼 글을 보고 올릴 수 있어요.</p>
	</div>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>
</body>
</html>
