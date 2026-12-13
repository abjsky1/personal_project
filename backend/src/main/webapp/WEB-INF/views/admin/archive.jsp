<%-- 관리자 보관함 (JM-132): 지운 글을 모아 둔다. 운영자가 지운 글과 작성자가 지운 글을, 지운 시각이 늦은 순으로 24개씩.
     피드와 글 화면에는 나오지 않고 여기서만 보인다 (사진도 관리자 주소 /admin/images/로 연다. 공개 주소는 지운 글의 사진을 내주지 않는다).
     운영자가 지운 글은 "되돌리기"로 지우기 전처럼 다시 보이게 하고(나만 보기 글은 글쓴 회원에게만), 두 가지 모두 "완전 삭제"로 사진 파일과 댓글, 위치, AI 기록까지 지운다.
     번호는 링크가 아니다: 지운 글의 글 화면은 404다 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>보관함 - 찍먹 관리자</title>
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
</head>
<body>
<main class="admin">
	<c:set var="adminTab" value="archive" />
	<%@ include file="/WEB-INF/views/admin/header.jspf" %>

	<c:if test="${not empty message}"><p class="admin-flash"><c:out value="${message}" /></p></c:if>
	<c:if test="${not empty error}"><p class="admin-flash error" role="alert"><c:out value="${error}" /></p></c:if>
	<p class="hint">지운 글 <strong class="archive-count">${archive.total}개</strong>를 지운 시각이 늦은 순으로 보여 줍니다. 피드와 글 화면에는 나오지 않습니다.
		운영자가 지운 글은 되돌릴 수 있고, 완전 삭제는 사진과 댓글, 위치, AI 기록까지 지워서 되돌릴 수 없습니다.</p>

	<c:choose>
		<c:when test="${empty archive.posts}">
			<p class="hint">보관함이 비어 있습니다.</p>
		</c:when>
		<c:otherwise>
			<ul class="admin-list">
				<c:forEach var="item" items="${archive.posts}">
					<c:set var="post" value="${item.summary}" />
					<li class="admin-row" id="archive-${post.id}">
						<a class="admin-thumb" href="/admin${post.imageUrl}" target="_blank" rel="noopener">
							<img src="/admin${post.thumbnailUrl}" alt="${post.id}번 글의 사진" loading="lazy">
						</a>
						<div class="admin-info">
							<p class="admin-head">
								<span class="admin-no plain">${post.id}번</span>
								<strong><c:out value="${post.nickname}" /></strong>
							</p>
							<p class="admin-meta">
								<c:choose>
									<c:when test="${item.byAdmin}"><span class="archive-who by-admin">운영자가 지움</span></c:when>
									<c:otherwise><span class="archive-who">작성자가 지움</span></c:otherwise>
								</c:choose>
								<%-- 나만 보기 글 (JM-115): 닉네임 옆에 두면 좁은 휴대폰에서 닉네임이 한두 글자로 줄어서, 누가 지웠는지 옆에 둔다 --%>
								<c:if test="${post.privatePost}"><span class="private-tag">나만 보기</span></c:if>
								<%-- 주인이 탈퇴한 나만 보기 글 (JM-115): 되돌려도 아무도 볼 수 없어 되돌리기 단추를 두지 않는다 --%>
								<c:if test="${item.byAdmin and not item.restorable}"><span>주인이 탈퇴해 되돌릴 수 없음</span></c:if>
								<c:if test="${not empty item.deletedAt}"><span>지운 때 <c:out value="${item.deletedAt}" /></span></c:if>
								<span>올린 때 <c:out value="${post.createdAt}" /></span>
							</p>
							<p class="admin-meta">
								<span>조회 ${post.viewCount}</span>
								<span>좋아요 ${post.likeCount}</span>
								<span>댓글 ${post.commentCount}</span>
							</p>
							<%@ include file="/WEB-INF/views/admin/extra-photos.jspf" %>
							<p class="admin-meta">
								<%@ include file="/WEB-INF/views/admin/post-ai.jspf" %>
								<c:if test="${not empty post.memo}"><span class="admin-memo"><c:out value="${post.memo}" /></span></c:if>
							</p>
						</div>
						<div class="admin-actions">
							<c:if test="${item.restorable}">
								<form method="post" action="/admin/archive/${post.id}/restore" class="admin-restore"
									onsubmit="return confirm('${post.id}번 글을 되돌릴까요? 지우기 전처럼 다시 보입니다.');">
									<input type="hidden" name="_csrf" value="${csrf}">
									<input type="hidden" name="page" value="${archive.nav.page}">
									<button type="submit">되돌리기</button>
								</form>
							</c:if>
							<form method="post" action="/admin/archive/${post.id}/purge" class="admin-purge"
								onsubmit="return confirm('${post.id}번 글을 완전히 지울까요? 사진, 댓글, 위치, AI 기록까지 지워서 되돌릴 수 없습니다.');">
								<input type="hidden" name="_csrf" value="${csrf}">
								<input type="hidden" name="page" value="${archive.nav.page}">
								<button type="submit" class="danger">완전 삭제</button>
							</form>
						</div>
					</li>
				</c:forEach>
			</ul>
		</c:otherwise>
	</c:choose>

	<c:set var="nav" value="${archive.nav}" />
	<c:set var="pagerBase" value="/admin/archive?page=" />
	<%@ include file="/WEB-INF/views/common/pager.jspf" %>
</main>
</body>
</html>
