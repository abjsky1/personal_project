// 찍먹의 서비스 워커 (JM-120, 기획서 20.8): 끼니 알림(웹 푸시)을 받아 띄우고, 누르면 그 화면을 연다
// 화면을 저장해 두거나(오프라인) 요청을 가로채지 않는다. 알림 하나만 맡는다
// 서버가 보낸 내용(암호를 브라우저가 풀어 준 JSON): {title, body, url, tag} (서버의 ReminderMessage)

self.addEventListener('push' , function(event){
	let data = {};
	try{
		data = event.data ? event.data.json() : {};
	}catch(e){
		data = {};
	}
	// 아이폰과 크롬은 푸시를 받으면 반드시 알림을 하나 띄워야 한다 (안 띄우면 브라우저가 구독을 끊는다). 그래서 내용이 이상해도 띄운다
	const title = data.title || '찍먹';
	event.waitUntil(self.registration.showNotification(title , {
		body: data.body || '',
		icon: '/brand/apple-touch-icon.png',
		// 같은 tag의 앞 알림은 새 알림으로 바뀐다 (끼니마다 하나만 남는다)
		tag: data.tag || 'jjikmuk',
		data: {url: sameSite(data.url)}
	}));
});

// 알림을 누르면: 그 주소가 이미 열려 있으면 그 창으로, 아니면 새로 연다
self.addEventListener('notificationclick' , function(event){
	event.notification.close();
	const url = new URL(sameSite(event.notification.data && event.notification.data.url) , self.location.origin).href;
	event.waitUntil(clients.matchAll({type: 'window' , includeUncontrolled: true}).then(function(list){
		for(const client of list){
			if(client.url === url && 'focus' in client){
				return client.focus();
			}
		}
		return clients.openWindow(url);
	}));
});

// 우리 사이트 안의 주소만 연다. 주소를 실제로 풀어 보고 같은 사이트일 때만 ("/\다른곳" 같은 모양도 막는다). 아니면 첫 화면
function sameSite(path){
	try{
		const url = new URL(typeof path === 'string' ? path : '/' , self.location.origin);
		return url.origin === self.location.origin ? url.pathname + url.search : '/';
	}catch(e){
		return '/';
	}
}
