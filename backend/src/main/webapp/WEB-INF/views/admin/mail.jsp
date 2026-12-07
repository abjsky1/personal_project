<%-- 관리자 메일 (JM-114 둘째 조각): SES 시험 메일 보내기와 최근 메일 알림(mail_events).
     시험은 SES 메일박스 시뮬레이터 주소로만 보낸다 (샌드박스 해제 승인의 조건). 운영(app.member.mailer=ses)에서만 단추가 보인다.
     알림은 SES → SNS → 우편함(SQS) → MailEventReader가 남긴 줄이다. 한 줄의 값은 AdminMailController.Row --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>메일 - 찍먹 관리자</title>
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
</head>
<body>
<main class="admin">
	<c:set var="adminTab" value="mail" />
	<%@ include file="/WEB-INF/views/admin/header.jspf" %>

	<c:if test="${not empty message}"><p class="admin-flash"><c:out value="${message}" /></p></c:if>

	<section class="stats-card">
		<h2>시험 메일</h2>
		<c:choose>
			<c:when test="${sesOn}">
				<p class="hint">SES 메일박스 시뮬레이터로 보냅니다. 실제 사람에게 가지 않고, 반송과 스팸 신고가 와도 평판에 세지 않습니다. 보낸 뒤 몇 초 지나 새로 고치면 아래에 알림이 보입니다.</p>
				<div class="mail-tests">
					<c:forEach var="simulator" items="${simulators}">
						<form method="post" action="/admin/mail/test">
							<input type="hidden" name="_csrf" value="${csrf}">
							<input type="hidden" name="to" value="${simulator}">
							<button type="submit">${simulator.label}</button>
						</form>
					</c:forEach>
				</div>
			</c:when>
			<c:otherwise>
				<p class="hint">이 서버는 SES로 메일을 보내지 않습니다 (app.member.mailer가 ses가 아님). 운영 서버에서만 시험할 수 있습니다.</p>
			</c:otherwise>
		</c:choose>
	</section>

	<section class="stats-card">
		<h2>최근 메일 알림</h2>
		<c:choose>
			<c:when test="${empty events}">
				<p class="hint">아직 받은 알림이 없습니다.</p>
			</c:when>
			<c:otherwise>
				<div class="mail-events">
					<table class="stats-table">
						<tr><th>때 (한국)</th><th>종류</th><th>까닭</th><th>메일</th><th>받는 곳</th><th>닿기까지</th></tr>
						<c:forEach var="event" items="${events}">
							<tr>
								<td>${event.at}</td>
								<td>${event.type}</td>
								<td><c:out value="${event.detail}" /></td>
								<td>${event.kind}</td>
								<td><c:out value="${event.domain}" /></td>
								<td><c:if test="${event.deliveryMs != null}">${event.deliveryMs} ms</c:if></td>
							</tr>
						</c:forEach>
					</table>
				</div>
			</c:otherwise>
		</c:choose>
		<p class="stats-note">최근 50줄입니다. 반송과 스팸 신고가 온 주소에는 SES가 다시 보내지 않습니다 (계정 금지 목록). 금지 목록에서 빼려면 SES 콘솔의 금지 목록에서 주소를 찾아 제거합니다.</p>
	</section>
</main>
</body>
</html>
