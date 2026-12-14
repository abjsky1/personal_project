<%-- 게시글 상세 화면 --%>
<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%-- fmt:formatNumber: 숫자를 보기 좋게 바꾼다 (1650.0 → 1,650) --%>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<%-- Spring의 form 태그: 댓글 입력칸을 commentForm과 연결하고 검사 메시지를 칸마다 보여 준다 (new.jsp와 같음) --%>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>사진 상세 - 찍먹</title>
<link rel="stylesheet" href="<c:url value='/css/app.css' />">
<%@ include file="/WEB-INF/views/common/head.jspf" %>
</head>
<body>
<main>
	<header class="top">
		<%-- data-back: "보고 있던 목록 쪽으로 돌아가는 링크"라는 표시. 주소는 첫 쪽으로 적어 두고,
		     common/footer.jspf의 스크립트가 방문자가 보던 쪽의 주소로 바꿔 준다 (JM-71, 피드백 10번) --%>
		<a href="/" data-back>← 목록</a>
	</header>

	<%-- PC에서는 왼쪽 사진 | 오른쪽 내용, 휴대폰에서는 사진 아래에 내용 (app.css의 .detail) --%>
	<div class="detail">
		<%-- ${post}: Controller가 Model에 넣은 글 하나 --%>
		<%-- 사진 검토 (JM-80): AI가 음식이 아니라고 본 글은 운영자가 올리기 전까지 사진 대신 안내를 보여 준다 (목록과 같다) --%>
		<%-- 사진 여러 장 (JM-56): 가로로 넘겨 본다 (app.css의 .photo-slider). 휴대폰은 손가락으로 밀고, PC는 양옆의 화살표를 누른다.
		     사진을 가린 글은 모든 장을 가린다 (AI가 모든 장을 함께 보고 정했다). 한 장인 글은 예전과 똑같다 --%>
		<c:choose>
			<c:when test="${post.photoHeld}"><div class="photo-held detail-held">관리자가 사진을 검토 중입니다</div></c:when>
			<c:when test="${post.photoCount > 1}">
				<div class="photo-slider" id="photo-slider">
					<div class="photo-track" id="photo-track">
						<%-- 모든 장을 바로 불러온다: 넘길 때 불러오면(loading="lazy") 회색 칸이 먼저 보이고, 더 긴 사진이 늦게 뜨면 아래 내용이 밀린다 (PR 전 검토).
						     varStatus.count: 1부터 세는 차례 --%>
						<c:forEach var="photoUrl" items="${post.photoUrls}" varStatus="photo">
							<img src="${photoUrl}" alt="음식 사진 ${photo.count}/${post.photoCount}">
						</c:forEach>
					</div>
					<p class="photo-now"><span id="photo-now">1</span> / ${post.photoCount}</p>
					<button type="button" class="photo-prev" id="photo-prev" aria-label="이전 사진" hidden>‹</button>
					<button type="button" class="photo-next" id="photo-next" aria-label="다음 사진">›</button>
				</div>
			</c:when>
			<c:otherwise><img src="${post.imageUrl}" alt="음식 사진"></c:otherwise>
		</c:choose>

		<div>
			<%-- 조회수 (JM-72): 사람이 이 화면을 열 때마다 1 오른다. 댓글을 쓰고 돌아온 화면, 봇은 세지 않는다 (PostController) --%>
			<%-- 나만 보기 글 (JM-115): 글쓴 회원에게만 보이는 글이라 조회수 대신 "나만 보기"를 둔다 (조회수를 세지 않는다) --%>
			<%-- 끼니 (JM-51, 회원의 글): 올린 때 다음에. 먹은 날은 남에게 보이지 않는다 (글쓴 회원은 아래 "끼니와 날짜"에서 본다) --%>
			<p class="meta"><strong><c:out value="${post.nickname}" /></strong><span><c:out value="${post.createdAt}" /></span><c:if test="${not empty post.meal}"><span class="meal-tag">${post.meal.label}</span></c:if><c:choose><c:when test="${post.privatePost}"><span class="private-tag">나만 보기</span></c:when><c:otherwise><span>조회 ${post.viewCount}</span></c:otherwise></c:choose></p>
			<%-- id="memo-text": 메모 수정 칸이 펼쳐져 있는 동안 아래 script가 이 글자를 숨긴다 --%>
			<c:if test="${not empty post.memo}">
				<p class="memo" id="memo-text"><c:out value="${post.memo}" /></p>
			</c:if>

			<%-- 글쓴이가 쓰는 두 가지: 메모 수정, 글 삭제 (JM-53). 작은 글자로 한 줄에 놓고, 누르면 그 자리에 칸이 펼쳐진다.
			     details/summary: JavaScript 없이 되는 HTML 기본 기능이고, 댓글의 "답글", "삭제"와 같은 방식이다.
			     name이 같은 details는 하나를 펼치면 다른 하나가 접힌다 (이 기능이 없는 옛 브라우저에서는 둘 다 펼쳐질 뿐이다).
			     가입이 없어 누가 작성자인지 미리 알 수 없으므로 누구에게나 보인다. 그래서 펼치기 전에는 작은 글자만 둔다:
			     처음에는 삭제용 비밀번호 칸과 빨간 버튼이 늘 보였는데, 지울 일이 없는 사람도 계속 보게 돼서 접었다 (운영자 검토).
			     회원의 글 (JM-115): 글쓴 회원(owner)에게만 이 줄이 보이고 비밀번호 칸이 없다. 셋째로 "공개 바꾸기"가 있다.
			     다른 사람에게는 이 줄이 없다 (로그인으로만 고칠 수 있어서 누를 수 있는 것이 없다).
			     탈퇴로 회원 번호가 비워진 글도 이 줄이 없다 (비밀번호가 없어 누구도 고치거나 지울 수 없다. post.passwordPost가 false)
			     _csrf: 로그인한 사람이 보는 화면이면 form마다 넣는다 (우리 화면에서 보낸 form인지, PostController.formMember) --%>
			<c:if test="${post.passwordPost or owner}">
			<div class="post-actions">
				<%-- 메모 수정 (피드백 7번): 글을 올릴 때 넣은 비밀번호가 맞아야 저장된다.
				     memoError, memoDraft: 저장하지 못했을 때 Controller가 redirect하면서 넘긴 메시지와 고쳐 쓰던 메모 (한 번만 보인다).
				     그때는 칸을 펼친 채로(open) 쓰던 메모를 다시 채워서 보여 준다. --%>
				<details class="memo-edit" id="memo-edit" name="post-action"<c:if test="${not empty memoError}"> open</c:if>>
					<summary>메모 수정</summary>
					<form class="memo-edit-form" action="/posts/${post.id}/memo" method="post">
						<c:if test="${not empty csrf}"><input type="hidden" name="_csrf" value="${csrf}"></c:if>
						<textarea name="memo" maxlength="300" rows="3" placeholder="메모" aria-label="메모"><c:out value="${not empty memoError ? memoDraft : post.memo}" /></textarea>
						<c:choose>
							<c:when test="${owner}">
								<button type="submit">저장</button>
								<p class="hint">메모를 비우고 저장하면 메모가 없어져요.</p>
							</c:when>
							<c:otherwise>
								<input type="password" name="password" maxlength="20" placeholder="비밀번호" aria-label="비밀번호" required>
								<button type="submit">저장</button>
								<p class="hint">글을 올릴 때 넣은 비밀번호를 입력해 주세요. 메모를 비우고 저장하면 메모가 없어져요.</p>
							</c:otherwise>
						</c:choose>
						<c:if test="${not empty memoError}">
							<p class="error"><c:out value="${memoError}" /></p>
						</c:if>
					</form>
				</details>

				<%-- 글 삭제: 작성할 때 입력한 비밀번호가 맞아야 지워진다. 확인 창과 연속 누름 막기는 아래 script에서 처리한다.
				     deleteError: 비밀번호가 틀렸을 때 Controller가 redirect하면서 넘긴 메시지 (한 번만 보인다). 그때는 칸을 펼친 채로 보여 준다. --%>
				<details class="post-delete" id="post-delete" name="post-action"<c:if test="${not empty deleteError}"> open</c:if>>
					<summary>글 삭제</summary>
					<form class="post-delete-form" action="/posts/${post.id}/delete" method="post">
						<c:if test="${not empty csrf}"><input type="hidden" name="_csrf" value="${csrf}"></c:if>
						<c:if test="${not owner}"><input type="password" name="password" maxlength="20" placeholder="비밀번호" aria-label="비밀번호" required></c:if>
						<button type="submit" class="danger">삭제</button>
						<c:if test="${not empty deleteError}">
							<p class="error"><c:out value="${deleteError}" /></p>
						</c:if>
					</form>
				</details>

				<%-- 끼니와 날짜 (JM-51): 글쓴 회원만. 끼니 다섯 가운데 하나와 먹은 날 (1년 전부터 오늘까지)
				     mealError: 칸이 틀렸을 때 Controller가 redirect하면서 넘긴 문구 (한 번만). 그때는 칸을 펼친 채로 보여 준다
				     끼니를 채우기 전의 예전 글(끼니가 비어 있음)은 아무것도 골라져 있지 않다 --%>
				<c:if test="${owner}">
					<details class="post-meal" id="post-meal" name="post-action"<c:if test="${not empty mealError}"> open</c:if>>
						<summary>끼니와 날짜<c:if test="${not empty post.eatenOn}"> (<c:out value="${post.meal.label}" />, ${post.eatenOn.monthValue}월 ${post.eatenOn.dayOfMonth}일)</c:if></summary>
						<form class="post-meal-form" action="/posts/${post.id}/meal" method="post">
							<c:if test="${not empty csrf}"><input type="hidden" name="_csrf" value="${csrf}"></c:if>
							<fieldset class="choice meal-choice">
								<legend class="sr-only">끼니</legend>
								<c:forEach var="meal" items="${meals}">
									<label class="checkbox"><input type="radio" name="meal" value="${meal}"<c:if test="${post.meal == meal}"> checked</c:if>> ${meal.label}</label>
								</c:forEach>
							</fieldset>
							<%-- 가장 이른 날: 1년 전. 1년이 지난 글이면 그 글의 날짜 (날짜는 그대로 두고 끼니만 고칠 수 있게. 서버도 그 날짜는 받는다)
							     날짜 글자("2026-12-09")는 글자끼리 비교해도 날짜 차례와 같다 --%>
							<c:set var="mealMin" value="${firstDay}" />
							<c:if test="${not empty post.eatenOn and post.eatenOn.toString() lt firstDay}"><c:set var="mealMin" value="${post.eatenOn}" /></c:if>
							<input type="date" name="eatenOn" value="${post.eatenOn}" min="${mealMin}" max="${today}" aria-label="먹은 날" required>
							<button type="submit">저장</button>
							<p class="hint">끼니는 피드에도 보이고, 먹은 날은 마이페이지의 내 기록에만 써요.</p>
							<c:if test="${not empty mealError}">
								<p class="error"><c:out value="${mealError}" /></p>
							</c:if>
						</form>
					</details>
				</c:if>

				<%-- 공개 바꾸기 (JM-115): 글쓴 회원만. 나만 보기 글이면 공개로, 공개 글이면 나만 보기로 바꾼다 --%>
				<c:if test="${owner}">
					<details class="post-visibility" id="post-visibility" name="post-action">
						<summary>공개 바꾸기</summary>
						<form class="post-visibility-form" action="/posts/${post.id}/visibility" method="post">
							<c:if test="${not empty csrf}"><input type="hidden" name="_csrf" value="${csrf}"></c:if>
							<c:choose>
								<c:when test="${post.privatePost}">
									<input type="hidden" name="visibility" value="PUBLIC">
									<button type="submit">모두에게 공개하기</button>
									<p class="hint">피드와 검색에 나오고 좋아요와 댓글을 받아요. 올린 때의 자리에 나와요.</p>
								</c:when>
								<c:otherwise>
									<input type="hidden" name="visibility" value="PRIVATE">
									<button type="submit">나만 보기로 바꾸기</button>
									<p class="hint">피드와 검색에서 빠지고 마이페이지의 내 글에서만 보여요. 받은 좋아요와 댓글은 다시 공개하면 그대로 보여요. 이미 본 사람의 브라우저에 남은 사진은 지우지 못해요.</p>
								</c:otherwise>
							</c:choose>
						</form>
					</details>
				</c:if>
			</div>
			</c:if>

			<%-- AI 분석 결과. AI 분석을 넣기 전에 올린 글은 ${analysis}가 비어 있어서 이 칸이 나오지 않는다. --%>
			<%-- 음식 이름과 설명도 사용자 입력처럼 c:out으로 찍는다. 사진 속 글자가 AI를 거쳐 HTML로 끼어들 수 있기 때문이다. --%>
			<c:if test="${not empty analysis}">
				<section class="analysis">
					<c:choose>
						<c:when test="${analysis.status == 'DONE'}">
							<%-- 합계 (JM-74): 한 줄에 칼로리와 탄수화물, 단백질, 지방을 가로로 놓고, 줄 끝에 누구의 값인지 꼬리표를 붙인다.
							       AI   = AI가 사진을 보고 추정한 값. 모든 글에 있다
							       REAL = 사진을 올린 사람이 확정한 값. "내가 보고 확정"으로 올린 글에만 둘째 줄로 나온다
							     확정했다고 AI의 줄을 지우지 않는다. 두 줄을 위아래로 놓아 비교할 수 있게 한다 (운영자 검토: "둘 다 보이면 좋겠다, 열이 맞으면 비교하는 재미도 있다").
							     두 줄은 한 격자(.nut) 안에 이어서 넣는다 → 칼로리는 칼로리끼리, 탄수화물은 탄수화물끼리 열이 맞는다 (app.css).
							     줄의 칸들은 nut-row.jspf가 그린다 (댓글의 comment-body.jspf와 같은 방식). 넘기는 값:
							       nut = 그 줄의 합계, nutOld = 흐리게 보일지 (확정한 글의 AI 줄), nutTag와 nutTagClass = 꼬리표의 글자와 색 --%>
							<div class="nut">
								<c:set var="nut" value="${analysis.aiTotals}" />
								<c:set var="nutOld" value="${analysis.confirmed}" />
								<c:set var="nutTag" value="AI" />
								<c:set var="nutTagClass" value="" />
								<%@ include file="/WEB-INF/views/posts/nut-row.jspf" %>
								<c:if test="${analysis.userMode}">
									<c:choose>
										<c:when test="${analysis.confirmed}">
											<c:set var="nut" value="${analysis.confirmedTotals}" />
											<c:set var="nutOld" value="${false}" />
											<c:set var="nutTag" value="REAL" />
											<c:set var="nutTagClass" value=" real" />
											<%@ include file="/WEB-INF/views/posts/nut-row.jspf" %>
										</c:when>
										<c:otherwise>
											<%-- 아직 확정하지 않은 글: 둘째 줄의 값 자리에는 "확정 전"만 둔다. 확정하면 이 자리에 값이 들어온다 --%>
											<span class="pending"><span class="tag wait">확정 전</span></span>
											<span class="who"><span class="tag real">REAL</span></span>
										</c:otherwise>
									</c:choose>
								</c:if>
							</div>
							<%-- 음식 표: AI가 본 음식의 줄은 언제나 그대로 둔다. 확정한 글에서는 음식마다 어떻게 했는지에 따라 줄이 달라진다 (row.change, FoodAnalysisView.FoodRow).
							       SAME    = AI의 답을 그대로 둠: 한 줄에 "AI와 같음"
							       CHANGED = 다른 음식으로 바꾸거나 양을 고침: AI의 줄은 흐리게 두고, 바로 아래에 REAL 줄
							       REMOVED = "이 음식 아님"으로 뺌: AI의 줄은 흐리게 두고, 아래에 뺐다는 REAL 줄
							     확정하지 않은 글(NONE)은 AI의 줄만 나온다. 양과 칼로리는 오른쪽으로 맞춰서 위아래 숫자를 견주기 쉽게 한다.
							     음식 이름은 사용자 입력처럼 c:out으로 찍는다 (직접 적은 이름은 실제로 사용자 입력이다). --%>
							<table>
								<thead>
									<tr><th>음식</th><th class="num">양</th><th class="num">칼로리</th></tr>
								</thead>
								<tbody>
									<c:forEach var="row" items="${analysis.rows}">
										<c:set var="replaced" value="${row.change == 'CHANGED' or row.change == 'REMOVED'}" />
										<tr<c:if test="${replaced}"> class="old"</c:if>>
											<td><c:out value="${row.ai.name}" /><c:if test="${row.change == 'SAME'}"> <span class="same">✓ AI와 같음</span></c:if></td>
											<td class="num"><fmt:formatNumber value="${row.ai.amountG}" maxFractionDigits="0" />g</td>
											<td class="num"><fmt:formatNumber value="${row.ai.kcal}" maxFractionDigits="0" /> kcal</td>
										</tr>
										<c:if test="${replaced}">
											<tr>
												<c:choose>
													<c:when test="${row.change == 'REMOVED'}">
														<td><span class="tag real">REAL</span> 이 음식 아님 (뺌)</td>
														<td class="num"></td>
														<td class="num">0 kcal</td>
													</c:when>
													<c:otherwise>
														<td><span class="tag real">REAL</span> <c:out value="${row.confirmed.name}" /></td>
														<td class="num"><fmt:formatNumber value="${row.confirmed.amountG}" maxFractionDigits="0" />g</td>
														<td class="num"><fmt:formatNumber value="${row.confirmed.kcal}" maxFractionDigits="0" /> kcal</td>
													</c:otherwise>
												</c:choose>
											</tr>
										</c:if>
									</c:forEach>
								</tbody>
							</table>
							<p class="hint"><c:out value="${analysis.comment}" /></p>
							<c:if test="${not empty analysis.confidenceLabel}">
								<p class="hint">AI의 확신 정도: <c:out value="${analysis.confidenceLabel}" /></p>
							</c:if>
							<c:if test="${analysis.userMode}">
								<p class="hint">${analysis.confirmed ? 'REAL은 사진을 올린 사람이 확정한 값이에요.' : 'REAL은 사진을 올린 사람이 확정하면 나와요.'}</p>
							</c:if>
							<p class="hint">AI 추정치이며 실제와 다를 수 있습니다. 의료나 영양 상담을 대신하지 않습니다.</p>

							<%-- 확정하기 (JM-74, 고쳐 쓰는 AI): 후보가 있고 아직 확정하지 않은 글에만 나온다.
							     확정은 글마다 한 번뿐이라, 확정한 글에는 이 칸이 없다 (서버가 confirmRows를 비워서 넘긴다).
							     메모 수정처럼 작은 글자를 누르면 그 자리에 펼쳐진다. 음식마다 셋 중 하나를 고르고 양을 고친 뒤 확정한다.
							       - 후보에서 고른다 (AI의 첫 답을 그대로 두는 것도 여기에 든다)
							       - 후보에 없으면 이름을 직접 적는다. 확정할 때 AI가 사진과 그 이름을 함께 보고 다시 계산한다.
							         글마다 한 번만 쓸 수 있어서, 이미 쓴 글에는 이 선택과 이름 칸이 나오지 않는다 (typedAllowed)
							       - 사진에 없는 음식이면 뺀다
							     confirmTrusted: 이 글을 방금 올린 브라우저인지 (서버가 세션으로 안다, PostController).
							       - 맞으면: 칸을 펼쳐서 보여 주고, 비밀번호를 묻지 않는다.
							       - 아니면(다른 사람, 다른 기기, 시간이 지난 뒤): 칸을 접어 두고, 확정하려면 글 비밀번호를 넣어야 한다.
							     저장하지 못해 돌아왔을 때(confirmError)도 펼친 채로 보여 준다. 메시지는 돌아오자마자 보이게 칸의 맨 위에 둔다.
							     confirmPicks, confirmAmounts, confirmNames: 저장하지 못했을 때 고르던 값 (한 번만 넘어온다). 있으면 그 값으로 다시 채운다.
							     data-kcal: 그 후보의 100g당 칼로리. script가 "지금 고른 대로면 몇 kcal"을 미리 보여 주는 데 쓴다. --%>
							<%-- 회원의 글은 글쓴 회원에게만 확정 칸이 있다 (JM-115). 탈퇴로 회원 번호가 비워진 글은 아무에게도 없다 --%>
							<c:if test="${not empty analysis.confirmRows and (post.passwordPost or owner)}">
								<details class="analysis-confirm" id="analysis-confirm"<c:if test="${not empty confirmError or confirmTrusted}"> open</c:if>>
									<summary>후보에서 고르거나 직접 적어서 확정하기</summary>
									<form class="analysis-confirm-form${confirmTrusted ? ' trusted' : ''}" action="/posts/${post.id}/confirm" method="post">
										<c:if test="${not empty csrf}"><input type="hidden" name="_csrf" value="${csrf}"></c:if>
										<c:if test="${not empty confirmError}">
											<p class="error"><c:out value="${confirmError}" /></p>
										</c:if>
										<c:forEach var="row" items="${analysis.confirmRows}">
											<%-- pickNow, nameNow, amountNow: 이 줄에 지금 채워 둘 값. 모두 글자다.
											     고른 것에는 "typed"처럼 숫자가 아닌 값도 있어서, 아래에서 숫자가 아니라 글자끼리 비교한다 (eq). --%>
											<c:set var="pickNow" value="${not empty confirmPicks ? confirmPicks[row.index] : '0'}" />
											<c:set var="nameNow" value="${not empty confirmNames ? confirmNames[row.index] : ''}" />
											<c:choose>
												<c:when test="${not empty confirmAmounts}">
													<c:set var="amountNow" value="${confirmAmounts[row.index]}" />
												</c:when>
												<c:otherwise>
													<fmt:formatNumber var="amountNow" value="${row.amountG}" maxFractionDigits="0" groupingUsed="false" />
												</c:otherwise>
											</c:choose>
											<div class="confirm-row">
												<select name="pick" aria-label="음식 ${row.index + 1}">
													<c:forEach var="option" items="${row.options}">
														<option value="${option.value}" data-kcal="${option.kcalPer100g}"<c:if test="${pickNow eq option.value}"> selected</c:if>><c:out value="${option.name}" /><c:if test="${option.value eq '0'}"> (AI의 첫 답)</c:if></option>
													</c:forEach>
													<c:if test="${analysis.typedAllowed}">
														<option value="typed"<c:if test="${pickNow eq 'typed'}"> selected</c:if>>후보에 없어요 (직접 적기)</option>
													</c:if>
													<option value="-1" data-kcal="0"<c:if test="${pickNow eq '-1'}"> selected</c:if>>이 음식 아님 (빼기)</option>
												</select>
												<%-- 직접 적는 이름 칸: 위에서 "후보에 없어요 (직접 적기)"를 고른 줄에만 보인다 (script가 줄에 typed 표시를 붙이고, app.css가 그때만 보여 준다).
												     보이지 않는 줄의 칸도 빈 값으로 함께 보내진다. 그래서 서버가 음식 순서대로 짝을 맞출 수 있다. --%>
												<c:if test="${analysis.typedAllowed}">
													<input type="text" name="name" class="confirm-name" value="<c:out value='${nameNow}' />" maxlength="30" autocomplete="off" placeholder="음식 이름 (예: 마라샹궈)" aria-label="음식 ${row.index + 1}의 이름">
												</c:if>
												<input type="number" name="amount" value="<c:out value='${amountNow}' />" min="1" max="5000" step="1" inputmode="numeric" aria-label="음식 ${row.index + 1}의 양 (g)" required>
												<span class="confirm-unit">g</span>
												<span class="confirm-kcal"></span>
											</div>
										</c:forEach>
										<p class="confirm-total">합계 <strong id="confirm-total"></strong></p>
										<c:choose>
											<c:when test="${confirmTrusted}">
												<button type="submit">확정</button>
												<c:choose>
													<c:when test="${owner}"><p class="hint">내 글이라 비밀번호 없이 확정할 수 있어요.</p></c:when>
													<c:otherwise><p class="hint">이 브라우저에서 방금 올린 글이라 비밀번호 없이 확정할 수 있어요.</p></c:otherwise>
												</c:choose>
											</c:when>
											<c:otherwise>
												<input type="password" name="password" maxlength="20" placeholder="비밀번호" aria-label="비밀번호" required>
												<button type="submit">확정</button>
												<p class="hint">글을 올릴 때 넣은 비밀번호를 입력해 주세요.</p>
											</c:otherwise>
										</c:choose>
										<c:choose>
											<c:when test="${analysis.typedAllowed}">
												<p class="hint">확정은 한 번만 할 수 있고, 확정한 뒤에는 바꿀 수 없어요. 후보에 없는 음식은 이름을 직접 적으면 AI가 사진과 함께 보고 다시 계산해요 (글마다 한 번).</p>
											</c:when>
											<c:otherwise>
												<p class="hint">확정은 한 번만 할 수 있고, 확정한 뒤에는 바꿀 수 없어요. 직접 적기는 이미 한 번 써서, 이제 후보에서만 고를 수 있어요.</p>
											</c:otherwise>
										</c:choose>
									</form>
								</details>
							</c:if>
						</c:when>
						<c:when test="${analysis.status == 'NOT_FOOD'}">
							<p>사진에서 음식을 찾지 못했어요.</p>
							<c:if test="${post.photoHeld}"><p class="hint held-note">관리자가 확인한 뒤에 사진을 보여 드리거나 글을 지워요.</p></c:if>
						</c:when>
						<c:when test="${analysis.status == 'FAILED'}">
							<p>칼로리 분석에 실패했어요.</p>
						</c:when>
						<c:when test="${analysis.status == 'LIMIT_EXCEEDED'}">
							<p>오늘 분석 횟수가 다 차서 이 사진은 칼로리를 분석하지 못했어요.</p>
						</c:when>
						<c:otherwise>
							<p id="analysis-pending">칼로리를 분석하고 있어요…</p>
						</c:otherwise>
					</c:choose>
				</section>
			</c:if>

			<%-- 좋아요 (JM-59, 피드백 9번): 누르면 숫자가 1 오른다. 화면을 새로 열지 않고, 아래 script가 서버에 알린 뒤 숫자만 바꾼다.
			     취소는 없다 (누가 눌렀는지 서버가 모른다). 누른 글은 이 브라우저가 기억해서, 다시 열어도 눌린 모양으로 보이고 또 누를 수 없다.
			     data-post-id: script가 읽어 갈 글 번호 / aria-pressed: 화면 읽기 프로그램에 "눌린 상태인지"를 알린다 --%>
			<%-- 나만 보기 글(JM-115)에는 좋아요와 댓글이 없다 --%>
			<c:if test="${not post.privatePost}">
			<p class="like-row">
				<button type="button" class="like-button" id="like-button" data-post-id="${post.id}" aria-pressed="false">
					<span class="like-icon" aria-hidden="true"></span>좋아요 <span id="like-count">${post.likeCount}</span>
				</button>
			</p>
			</c:if>
		</div>
	</div>

	<%-- 댓글: 사진, 내용 아래에 전체 폭으로. id="comments"는 댓글을 달거나 지운 뒤 이 자리로 바로 내려오기 위한 표시
	     나만 보기 글(JM-115)에는 댓글 칸이 없다 (Controller가 댓글을 읽지도 않는다) --%>
	<c:if test="${not post.privatePost}">
	<section class="comments" id="comments">
		<h2>댓글 ${comments.totalCount}개</h2>

		<c:if test="${empty comments.comments}">
			<p class="hint">첫 댓글을 남겨 보세요.</p>
		</c:if>

		<c:forEach var="comment" items="${comments.comments}">
			<%-- id="comment-번호": 비밀번호가 틀렸을 때 그 댓글 자리로 돌아오기 위한 표시 --%>
			<article class="comment" id="comment-${comment.id}">
				<c:choose>
					<%-- 지운 댓글에 답글이 남아 있으면 그 자리에 안내 글만 보여 준다 (닉네임, 내용, "답글" 칸 없음) --%>
					<c:when test="${not empty comment.deletedMessage}">
						<p class="comment-deleted"><c:out value="${comment.deletedMessage}" /></p>
					</c:when>
					<c:otherwise>
						<c:set var="shown" value="${comment}" />
						<%@ include file="/WEB-INF/views/posts/comment-body.jspf" %>
					</c:otherwise>
				</c:choose>

				<%-- 답글: 댓글 아래에 들여 써서 오래된 순으로 --%>
				<c:if test="${not empty comment.replies}">
					<div class="comment-replies">
						<c:forEach var="reply" items="${comment.replies}">
							<article class="comment" id="comment-${reply.id}">
								<c:set var="shown" value="${reply}" />
								<%@ include file="/WEB-INF/views/posts/comment-body.jspf" %>
							</article>
						</c:forEach>
					</div>
				</c:if>
			</article>
		</c:forEach>

		<%-- 더 볼 댓글이 있을 때만. 누르면 마지막 댓글 번호 다음부터 이어서 보여 준다. --%>
		<c:if test="${comments.nextCursor != null}">
			<a class="more" href="/posts/${post.id}?commentCursor=${comments.nextCursor}#comments">댓글 더 보기</a>
		</c:if>

		<%-- 댓글 쓰기. 검사에 걸리면 CommentController가 입력값과 메시지를 flash로 보내고, 여기서 칸을 채우고 메시지를 보여 준다. --%>
		<%-- 칸 id에 comment-를 붙이는 이유: 한 화면에 비밀번호 칸이 여럿(메모 수정, 글 삭제, 댓글)이라 서로 헷갈리지 않게 --%>
		<%-- 로그인한 회원(JM-137)은 닉네임과 비밀번호 칸 없이 회원의 닉네임으로 단다. 누구로 다는지는 따로 적지 않는다 (단 뒤에 댓글에 닉네임이 보인다).
		     _csrf: 우리 화면에서 보낸 form인지 --%>
		<form:form modelAttribute="commentForm" action="/posts/${post.id}/comments" method="post" cssClass="comment-form">
			<c:choose>
				<c:when test="${not empty loginMember}">
					<input type="hidden" name="_csrf" value="${csrf}">
				</c:when>
				<c:otherwise>
					<label for="comment-nickname">닉네임</label>
					<form:input path="nickname" id="comment-nickname" maxlength="20" />
					<form:errors path="nickname" cssClass="error" element="p" />

					<label for="comment-password">비밀번호</label>
					<form:password path="password" id="comment-password" maxlength="20" />
					<p class="hint">댓글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.</p>
					<form:errors path="password" cssClass="error" element="p" />
				</c:otherwise>
			</c:choose>

			<label for="comment-content">댓글</label>
			<form:textarea path="content" id="comment-content" maxlength="500" rows="3" />
			<form:errors path="content" cssClass="error" element="p" />

			<button type="submit">댓글 남기기</button>
		</form:form>
	</section>
	</c:if>

	<%-- 공통 바닥글 (개인정보처리방침 링크) --%>
	<%@ include file="/WEB-INF/views/common/footer.jspf" %>
</main>

<script>
	// 회원의 글을 남이 보면 메모 수정과 글 삭제 칸이 없고, 나만 보기 글에는 좋아요와 댓글 칸이 없다 (JM-115).
	// 그래서 칸마다 있을 때만 건다 (없는 칸을 찾으면 null이다)
	const deleteForm = document.querySelector('.post-delete-form');
	const deleteButton = deleteForm ? deleteForm.querySelector('button[type="submit"]') : null;

	if (deleteForm) {
		deleteForm.addEventListener('submit', function (event) {
			// confirm(): "정말 삭제할까요?" 창. 취소를 누르면 false → 전송을 멈춘다.
			if (!confirm('정말 삭제할까요?')) {
				event.preventDefault();
				return;
			}
			// 연속으로 누르면 두 번째 요청은 이미 지워진 글이라 "게시글을 찾을 수 없습니다" 에러 화면이 나온다. → 첫 번째만 보낸다.
			deleteButton.disabled = true;
			deleteButton.textContent = '삭제하는 중…';
		});
	}

	// 댓글 쓰기도 연속으로 누르면 같은 댓글이 여러 개 달리므로, 첫 번째 누름에서 버튼을 막는다.
	const commentForm = document.querySelector('.comment-form');
	const commentButton = commentForm ? commentForm.querySelector('button[type="submit"]') : null;

	if (commentForm) {
		commentForm.addEventListener('submit', function () {
			commentButton.disabled = true;
			commentButton.textContent = '남기는 중…';
		});
	}

	// 답글도 같은 이유로 첫 번째 누름에서 버튼을 막는다. 답글 칸은 댓글마다 있어서 전부 찾아서 건다.
	const replyForms = document.querySelectorAll('.reply-form');

	replyForms.forEach(function (form) {
		form.addEventListener('submit', function () {
			const button = form.querySelector('button[type="submit"]');
			button.disabled = true;
			button.textContent = '남기는 중…';
		});
	});

	// 회원이 자기 댓글을 지우는 칸(JM-137)은 비밀번호 칸이 없어 한 번 누르면 바로 지워진다. 글 삭제처럼 한 번 더 묻는다
	const commentDeleteForms = document.querySelectorAll('.comment-delete-form');

	commentDeleteForms.forEach(function (form) {
		form.addEventListener('submit', function (event) {
			if (!form.querySelector('input[name="password"]') && !confirm('이 댓글을 지울까요?')) {
				event.preventDefault();
				return;
			}
			const button = form.querySelector('button[type="submit"]');
			button.disabled = true;
			button.textContent = '삭제하는 중…';
		});
	});

	// 메모 수정 (JM-53): 칸이 펼쳐져 있는 동안에는 위의 메모 글자를 숨긴다 (같은 글이 두 번 보이지 않게). 접으면 다시 보인다.
	// 칸을 펼치는 것 자체는 HTML(details)이 하므로, 이 부분이 실행되지 않아도 메모는 고칠 수 있다.
	const memoEdit = document.getElementById('memo-edit');
	const memoText = document.getElementById('memo-text');
	const memoForm = memoEdit ? memoEdit.querySelector('form') : null;
	const memoButton = memoForm ? memoForm.querySelector('button[type="submit"]') : null;

	function syncMemoText() {
		// 메모가 없는 글에는 memoText가 없다
		if (memoText) {
			memoText.hidden = memoEdit.open;
		}
	}

	if (memoEdit) {
		// toggle: 펼치거나 접을 때마다 실행된다
		memoEdit.addEventListener('toggle', syncMemoText);
		// 저장하지 못해 돌아온 화면은 처음부터 펼쳐져 있으므로, 화면이 뜰 때도 한 번 맞춘다
		syncMemoText();

		// 연속으로 눌러 같은 요청이 여러 번 가지 않게, 첫 번째 누름에서 버튼을 막는다.
		memoForm.addEventListener('submit', function () {
			memoButton.disabled = true;
			memoButton.textContent = '저장하는 중…';
		});
	}

	// 좋아요 (JM-59). 나만 보기 글에는 없다
	const likeButton = document.getElementById('like-button');
	if (likeButton) {
		setUpLike();
	}

	function setUpLike() {
		const likeCount = document.getElementById('like-count');
		const postId = likeButton.dataset.postId;
		const likedKey = 'liked:' + postId;

		// localStorage: 브라우저에 남는 저장소 (탭을 닫아도 남는다). 서버로 보내지 않는다.
		// 저장소를 막아 둔 브라우저에서는 여기서 오류가 난다 → 기억하지 못할 뿐 좋아요는 누를 수 있다
		let likedStore = null;
		try {
			likedStore = window.localStorage;
			likedStore.getItem(likedKey);
		} catch (error) {
			likedStore = null;
		}

		// 눌린 모양으로 바꾸고 더 누를 수 없게 한다
		function showLiked() {
			likeButton.classList.add('liked');
			likeButton.disabled = true;
			likeButton.setAttribute('aria-pressed', 'true');
		}

		// 전에 이 브라우저에서 누른 글이면 처음부터 눌린 모양으로
		if (likedStore && likedStore.getItem(likedKey)) {
			showLiked();
		}

		likeButton.addEventListener('click', async function () {
			// 응답을 기다리는 동안 또 누르지 못하게 먼저 막는다
			likeButton.disabled = true;
			try {
				const response = await fetch('/api/posts/' + postId + '/like', { method: 'POST' });
				if (response.ok) {
					// 화면의 숫자를 서버가 센 값으로 바꾼다 (그사이 다른 사람이 누른 것도 반영된다)
					const body = await response.json();
					likeCount.textContent = body.likeCount;
					if (likedStore) {
						likedStore.setItem(likedKey, '1');
					}
					showLiked();
					return;
				}
				if (response.status === 429) {
					// 이 글에 좋아요가 짧은 시간에 너무 많이 눌렸을 때 (숫자 부풀리기를 막는 서버의 제한)
					alert('지금은 이 글에 좋아요가 몰려 있어요. 잠시 후 다시 눌러 주세요.');
				}
			} catch (error) {
				// 휴대폰 연결이 잠깐 끊긴 경우 등: 아래에서 버튼을 풀어 다시 누를 수 있게 한다
			}
			likeButton.disabled = false;
		});
	}

	// 확정하기 (JM-74, 고쳐 쓰는 AI)
	const confirmBox = document.getElementById('analysis-confirm');
	let confirmButton = null;
	// 후보가 없는 글과 이미 확정한 글에는 확정 칸이 없다
	if (confirmBox) {
		const confirmForm = confirmBox.querySelector('form');
		const confirmRows = confirmForm.querySelectorAll('.confirm-row');
		const confirmTotal = document.getElementById('confirm-total');
		confirmButton = confirmForm.querySelector('button[type="submit"]');

		// 줄마다 고른 것에 맞춰 칸을 맞추고, 지금 고른 대로면 몇 kcal인지 줄마다, 그리고 합계로 미리 보여 준다 (100g당 칼로리 × 양 ÷ 100).
		// 보여 주기만 하는 숫자다. 확정할 때는 서버가 저장해 둔 후보로 다시 계산한다.
		// 직접 적은 음식은 여기서 계산할 수 없다 (확정할 때 AI가 계산한다). 그 줄에는 숫자 대신 안내를 넣는다.
		function showConfirmTotal() {
			let total = 0;
			let typedCount = 0;
			confirmRows.forEach(function (row) {
				const select = row.querySelector('select');
				const amountInput = row.querySelector('input[name="amount"]');
				// 직접 적기를 이미 쓴 글에는 이름 칸이 없다 (null)
				const nameInput = row.querySelector('input[name="name"]');
				const removed = select.value === '-1';
				const typed = select.value === 'typed';
				const per100g = Number(select.selectedOptions[0].dataset.kcal) || 0;
				const amount = Number(amountInput.value) || 0;
				const kcal = removed || typed ? 0 : Math.round(per100g * amount / 100);
				total += kcal;
				if (typed) {
					typedCount += 1;
				}
				// 뺀 음식은 흐리게 보이고, 양을 적지 않아도 된다
				row.classList.toggle('removed', removed);
				amountInput.required = !removed;
				// 직접 적는 줄에만 이름 칸이 보이고 (app.css의 .confirm-row.typed), 그때는 이름을 꼭 적어야 한다
				row.classList.toggle('typed', typed);
				if (nameInput) {
					nameInput.required = typed;
				}
				row.querySelector('.confirm-kcal').textContent = typed ? '확정할 때 AI가 계산' : kcal.toLocaleString() + ' kcal';
			});
			// 직접 적은 음식은 아직 몇 kcal인지 모른다: 나머지 음식의 합계 뒤에 덧붙여 알리고, 나머지가 없으면 안내만 보여 준다
			let totalText = total.toLocaleString() + ' kcal';
			if (typedCount > 0) {
				totalText = total > 0 ? totalText + ' + 직접 적은 음식' : '확정할 때 AI가 계산';
			}
			confirmTotal.textContent = totalText;
		}

		// input: 양이나 이름을 고칠 때마다, change: 고른 것을 바꿀 때
		confirmForm.addEventListener('input', showConfirmTotal);
		confirmForm.addEventListener('change', showConfirmTotal);
		showConfirmTotal();

		confirmForm.addEventListener('submit', function (event) {
			// 확정은 글마다 한 번뿐이라, 보내기 전에 한 번 더 묻는다. 취소를 누르면 false → 전송을 멈춘다. (글 삭제와 같은 방식)
			const hasTyped = confirmForm.querySelector('.confirm-row.typed') !== null;
			const question = hasTyped
				? '확정하면 다시 바꿀 수 없어요. 직접 적기도 글마다 한 번만 쓸 수 있어요. 확정할까요?'
				: '확정하면 다시 바꿀 수 없어요. 확정할까요?';
			if (!confirm(question)) {
				event.preventDefault();
				return;
			}
			// 연속으로 눌러 같은 요청이 여러 번 가지 않게, 첫 번째 누름에서 버튼을 막는다.
			// 직접 적은 음식이 있으면 AI의 답을 기다리느라 몇 초 걸린다.
			confirmButton.disabled = true;
			confirmButton.textContent = hasTyped ? 'AI가 계산하는 중…' : '확정하는 중…';
		});
	}

	// "뒤로 가기"로 이 화면이 되살아났을 때 버튼이 막힌 채로 남지 않게 원래대로 돌려놓는다.
	window.addEventListener('pageshow', function () {
		if (deleteButton) {
			deleteButton.disabled = false;
			deleteButton.textContent = '삭제';
		}
		if (memoButton) {
			memoButton.disabled = false;
			memoButton.textContent = '저장';
		}
		if (confirmButton) {
			confirmButton.disabled = false;
			confirmButton.textContent = '확정';
		}
		if (commentButton) {
			commentButton.disabled = false;
			commentButton.textContent = '댓글 남기기';
		}
		replyForms.forEach(function (form) {
			const button = form.querySelector('button[type="submit"]');
			button.disabled = false;
			button.textContent = '답글 남기기';
		});
		commentDeleteForms.forEach(function (form) {
			const button = form.querySelector('button[type="submit"]');
			button.disabled = false;
			button.textContent = '삭제';
		});
	});
</script>

<%-- 사진 넘겨 보기 (JM-56): 사진이 여러 장이고 가리지 않은 글에만 있다 --%>
<c:if test="${post.photoCount > 1 and not post.photoHeld}">
<script>
	// 지금 보이는 사진의 차례를 "1 / 3"에 적고, 처음 사진에서는 이전 화살표를, 마지막 사진에서는 다음 화살표를 숨긴다.
	// 넘기는 것은 브라우저가 한다 (app.css의 scroll-snap). 여기서는 화살표를 누르면 한 장만큼 옮기고, 옮겨진 자리를 읽기만 한다.
	// 중괄호로 묶는다: 이 화면의 다른 script와 이름(const)이 겹치지 않게 (중괄호 안의 const는 그 안에서만 보인다)
	{
		const track = document.getElementById('photo-track');
		const now = document.getElementById('photo-now');
		const prev = document.getElementById('photo-prev');
		const next = document.getElementById('photo-next');
		const count = track.children.length;

		// 지금 사진의 차례 (0부터): 넘긴 거리를 한 장의 폭으로 나눠 반올림한다
		// 함수도 const로 둔다: 중괄호 안의 function 선언은 옛 규칙 때문에 화면 전체의 이름이 된다
		const currentPhoto = function(){
			return Math.round(track.scrollLeft / track.clientWidth);
		};

		const showCurrent = function(){
			const index = currentPhoto();
			now.textContent = index + 1;
			// 누르던 화살표가 숨으면 키보드의 초점이 화면 맨 앞으로 튄다. 그 전에 반대쪽 화살표로 옮긴다 (PR 전 검토)
			if(index === 0 && document.activeElement === prev){
				next.focus();
			}
			if(index === count - 1 && document.activeElement === next){
				prev.focus();
			}
			prev.hidden = index === 0;
			next.hidden = index === count - 1;
		};

		// 늘 첫 장부터 보인다. 아이폰 사파리에서 올린 직후 마지막 장("4 / 4")에서 열렸다 (운영자 12-14).
		// 사진이 아직 오지 않아 칸의 크기가 정해지지 않은 사이에 사파리가 마지막 칸에 맞춰 두고, 사진이 오면 그 칸으로 다시 맞춘 것으로 본다
		// (크롬에서는 첫 장. app.css에서 오기 전의 칸에도 크기를 준다). 그래서 사진이 하나 올 때마다, 사람이 아직 넘기지 않았으면 첫 장으로 되돌린다.
		// 예전에는 분석이 끝나 화면을 다시 불러올 때 보던 사진을 기억해 그 자리로 갔는데, 그 기억이 마지막 장을 다시 열 수 있어 뺐다
		let touched = false;
		const startAtFirst = function(){
			if(!touched && track.scrollLeft !== 0){
				track.scrollLeft = 0;
			}
			showCurrent();
		};
		// 사람이 넘기기 시작한 뒤에는 되돌리지 않는다. 사진 위에서 화면을 위아래로 올리거나 톡 누르기만 한 것은 넘긴 것으로 치지 않는다 (PR 전 검토):
		// 손가락이 닿은 동안(fingerDown) 칸이 옆으로 움직였을 때(아래 scroll), 휠을 옆으로 돌렸을 때(deltaX), 칸에서 키를 눌렀을 때, 화살표 단추
		let fingerDown = false;
		track.addEventListener('touchstart' , function(){
			fingerDown = true;
		} , {passive: true});
		['touchend' , 'touchcancel'].forEach(function(name){
			track.addEventListener(name , function(){
				fingerDown = false;
			} , {passive: true});
		});
		track.addEventListener('wheel' , function(event){
			if(event.deltaX !== 0){
				touched = true;
			}
		} , {passive: true});
		track.addEventListener('keydown' , function(){
			touched = true;
		});
		// 사진이 온 바로 그때와, 그 뒤 화면을 다시 그리기 직전(requestAnimationFrame)에 한 번 더: 사파리가 칸을 다시 맞추는 때가 어느 쪽이어도 첫 장에 남게
		const startAtFirstSoon = function(){
			startAtFirst();
			requestAnimationFrame(startAtFirst);
		};
		Array.from(track.children).forEach(function(img){
			if(!img.complete){
				img.addEventListener('load' , startAtFirstSoon);
			}
		});
		window.addEventListener('load' , startAtFirstSoon);
		startAtFirstSoon();

		// 화살표로 가는 중인 사진의 차례. 부드럽게 넘어가는 동안 또 누르면 지금 자리 대신 여기서 한 장 더 간다
		// (지금 자리로 세면 빠르게 두 번 눌러도 한 장만 넘어간다). 넘기기가 멈추고 0.2초 뒤에 비운다: 손가락으로 민 뒤에는 그 자리부터 센다
		let target = null;
		let settle = null;

		// step: 다음은 1, 이전은 -1. 처음과 마지막 사진을 넘어가지 않는다
		const go = function(step){
			const from = target === null ? currentPhoto() : target;
			target = Math.min(Math.max(from + step , 0) , count - 1);
			track.scrollTo({left: target * track.clientWidth, behavior: 'smooth'});
		};

		// scroll: 넘기는 동안 여러 번 불린다. 글자와 화살표만 바꾸므로 가볍다
		track.addEventListener('scroll', function(){
			if(fingerDown){
				touched = true;
			}
			showCurrent();
			clearTimeout(settle);
			settle = setTimeout(function(){
				target = null;
			} , 200);
		});
		prev.addEventListener('click', function(){
			touched = true;
			go(-1);
		});
		next.addEventListener('click', function(){
			touched = true;
			go(1);
		});
	}
</script>
</c:if>

<%-- 분석 중일 때만 실행한다. 분석이 끝났는지 2초마다 서버에 물어보고(폴링), 끝나면 화면을 새로 열어 결과를 보여 준다. --%>
<%-- 결과를 JavaScript로 다시 그리지 않고 새로 여는 이유: 결과 화면을 위 JSP 한 곳에서만 관리하려고 --%>
<c:if test="${analysis.status == 'PENDING'}">
<script>
	const POLL_INTERVAL_MS = 2000;
	// 이만큼 기다려도 안 끝나면 그만 물어본다 (서버에 요청을 계속 보내지 않게)
	const MAX_WAIT_MS = 60000;
	const pollStartedAt = Date.now();

	async function checkAnalysis() {
		try {
			// fetch: 화면을 이동하지 않고 서버에 요청을 보낸다. await: 응답이 올 때까지 기다린다.
			const response = await fetch('/api/posts/${post.id}/analysis');
			if (response.ok) {
				const body = await response.json();
				if (body.status !== 'PENDING') {
					location.reload();
					return;
				}
			}
		} catch (error) {
			// 휴대폰 연결이 잠깐 끊긴 경우 등. 다음 차례에 다시 물어본다.
		}

		if (Date.now() - pollStartedAt >= MAX_WAIT_MS) {
			document.getElementById('analysis-pending').textContent = '분석이 오래 걸리고 있어요. 잠시 후 새로고침해 주세요.';
			return;
		}
		// setInterval 대신 응답을 받은 뒤에 다음 요청을 예약한다 → 응답이 느려도 요청이 겹쳐 쌓이지 않는다.
		setTimeout(checkAnalysis, POLL_INTERVAL_MS);
	}

	setTimeout(checkAnalysis, POLL_INTERVAL_MS);
</script>
</c:if>
</body>
</html>
