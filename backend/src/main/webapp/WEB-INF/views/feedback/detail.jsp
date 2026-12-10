<%-- 피드백 상세 화면 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>피드백 - 찍먹</title>
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<a href="/feedback" data-back>← 피드백 목록</a>
	</header>

	<article class="feedback-detail">
		<%-- 처리 상태 배지 + 제목 --%>
		<span class="badge ${feedback.progress.cssClass}"><c:out value="${feedback.progress.label}" /></span>
		<h1 class="feedback-title"><c:out value="${feedback.title}" /></h1>
		<p class="meta"><strong><c:out value="${feedback.nickname}" /></strong><span><c:out value="${feedback.createdAt}" /></span></p>

		<%-- 내용: 사용자 입력이라 c:out, 줄바꿈은 CSS로 --%>
		<p class="feedback-content"><c:out value="${feedback.content}" /></p>

		<%-- 운영자 답변: 달린 순서대로 모두 보여 준다 (JM-77). 답변을 다시 달아도 앞의 답변이 사라지지 않고 아래에 이어진다.
		     답변은 운영자 API로 단다. 없으면 아무것도 그리지 않는다.
		     id="reply-번호": 답변 번호를 페이지에 남겨 둔다 (댓글의 id="comment-번호"와 같은 방식).
		     잘못 단 답변을 지울 때 운영자가 이 번호를 쓴다 (기획서 16절) --%>
		<c:forEach var="reply" items="${feedback.replies}">
			<section class="admin-reply" id="reply-${reply.id}">
				<p class="meta"><strong>운영자 답변</strong><span><c:out value="${reply.createdAt}" /></span></p>
				<p class="feedback-content"><c:out value="${reply.content}" /></p>
			</section>
		</c:forEach>

		<%-- 작성자 삭제 (게시글 상세와 같은 방식)
		     회원이 남긴 피드백(JM-137)은 남긴 회원에게만 비밀번호 칸 없는 삭제를 보이고, 남에게는 삭제 칸이 없다 (회원의 글, 댓글과 같다) --%>
		<c:if test="${feedback.passwordFeedback or feedback.mine}">
			<form class="delete-form" action="/feedback/${feedback.id}/delete" method="post">
				<c:if test="${not empty csrf}"><input type="hidden" name="_csrf" value="${csrf}"></c:if>
				<c:if test="${feedback.passwordFeedback}">
					<label for="password">비밀번호</label>
					<input type="password" id="password" name="password" maxlength="20" required>
				</c:if>
				<c:if test="${not empty deleteError}">
					<p class="error"><c:out value="${deleteError}" /></p>
				</c:if>
				<button type="submit" class="danger">삭제</button>
			</form>
		</c:if>
	</article>

	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>

<script>
	// 남의 회원 피드백에는 삭제 칸이 없다 (JM-137) → 칸이 있을 때만 건다
	const deleteForm = document.querySelector('.delete-form');
	const deleteButton = deleteForm ? deleteForm.querySelector('button[type="submit"]') : null;

	if (deleteForm) {
		deleteForm.addEventListener('submit', function (event) {
			if (!confirm('정말 삭제할까요?')) {
				event.preventDefault();
				return;
			}
			deleteButton.disabled = true;
			deleteButton.textContent = '삭제하는 중…';
		});

		window.addEventListener('pageshow', function () {
			deleteButton.disabled = false;
			deleteButton.textContent = '삭제';
		});
	}
</script>
</body>
</html>
