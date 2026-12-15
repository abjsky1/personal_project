package backend.push.service;

import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.DayCompare;
import backend.body.model.dto.MyDayWithTarget;
import backend.body.service.BodyService;
import backend.member.model.entity.MemberLogin;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.service.DeviceNames;
import backend.member.service.MemberTokens;
import backend.post.model.entity.Meal;
import backend.post.model.vo.MealDay;
import backend.push.model.dto.ReminderForm;
import backend.push.model.dto.ReminderPage;
import backend.push.model.entity.MealReminder;
import backend.push.model.entity.MealReminderSend;
import backend.push.model.entity.PushSubscription;
import backend.push.model.repository.MealReminderRepository;
import backend.push.model.repository.MealReminderSendRepository;
import backend.push.model.repository.PushSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 끼니 알림 (JM-120, 기획서 20.8): 설정, 알림을 받는 기기, 알림 글, 보내기
// 끼니 30분 전에 알리는 일은 MealReminderScheduler가 1분마다 이 서비스를 불러 한다
@Slf4j
@Service
@RequiredArgsConstructor
public class MealReminderService {

    // 시험 알림은 회원마다 하루 10번까지 (기기마다 푸시 서버로 요청이 나가므로 마구 누르지 못하게)
    static final int TESTS_PER_DAY = 10;

    private final MealReminderRepository mealReminderRepository;
    private final MealReminderSendRepository mealReminderSendRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final MemberRepository memberRepository;
    private final MemberLoginRepository memberLoginRepository;
    private final BodyService bodyService;
    private final PushSender pushSender;
    private final TransactionTemplate transactionTemplate;

    // 회원마다 오늘 보낸 시험 알림 수. 서버 메모리에만 둔다 (다시 켜지면 0부터. 한도를 넘지 않게 하는 데만 쓴다)
    private final Map<Long , TestCount> testCounts = new ConcurrentHashMap<>();

    private record TestCount(LocalDate day , int count) {
    }

    public static int testsPerDay(){
        return TESTS_PER_DAY;
    }

    // 설정 칸의 값. 설정 줄이 없으면 꺼짐과 미리 정한 시각
    @Transactional(readOnly = true)
    public ReminderForm form(Long memberId){
        return ReminderForm.of(mealReminderRepository.findById(memberId).orElse(null));
    }

    // 알림 설정 화면의 나머지 값: 기기들, 보낼 수 있는지, 공개 열쇠
    @Transactional(readOnly = true)
    public ReminderPage page(Long memberId){
        List<ReminderPage.Device> devices = pushSubscriptionRepository.findByMemberIdOrderByIdAsc(memberId).stream()
                .map(ReminderPage.Device::of)
                .toList();
        return new ReminderPage(devices , pushSender.isReady() , pushSender.publicKey());
    }

    // 설정 저장. 회원 줄을 먼저 잠근다: 저장하는 사이 탈퇴했으면 저장하지 않는다 (탈퇴가 지운 뒤에 다시 생기지 않게, 몸 정보와 같다)
    // 회원이 없으면 false
    @Transactional
    public boolean save(Long memberId , ReminderForm form){
        if(memberRepository.lockForUpdate(memberId).isEmpty()){
            return false;
        }
        MealReminder reminder = mealReminderRepository.findById(memberId).orElseGet(() -> new MealReminder(memberId));
        reminder.change(form.isEnabled() , form.isHideNumbers() , form.breakfastTime() , form.lunchTime() , form.dinnerTime() , Instant.now());
        mealReminderRepository.save(reminder);
        log.info("Meal reminder saved: memberId={}, enabled={}, hideNumbers={}" , memberId , form.isEnabled() , form.isHideNumbers());
        return true;
    }

    public enum Subscribed {
        // 받았다
        OK ,
        // 주소나 열쇠가 틀렸다 (브라우저 회사의 푸시 서버가 아니거나, 열쇠 길이가 틀림)
        BAD ,
        // 회원이나 로그인이 없다 (그사이 탈퇴, 로그아웃)
        GONE
    }

    // 이 기기에서 알림 받기: 브라우저가 만든 푸시 자리를 지금 로그인에 묶어 저장한다
    // loginToken: 이 브라우저의 로그인 쿠키 값. 그 로그인이 끝나면 이 기기에는 보내지 않는다 (deliver)
    // 같은 주소가 있으면 지우고 새로 넣는다 (같은 기기에서 다른 회원으로 로그인했으면 새 회원 쪽으로 옮긴다).
    // 회원의 기기가 한도에 이르렀으면 가장 오래된 기기부터 지운다
    @Transactional
    public Subscribed subscribe(Long memberId , String loginToken , String endpoint , String p256dh , String auth , String userAgent){
        if(!PushEndpoints.isAllowed(endpoint) || !isKey(p256dh , 65) || !isKey(auth , 16)){
            log.warn("Push subscription refused: memberId={}" , memberId);
            return Subscribed.BAD;
        }
        MemberLogin login = MemberTokens.isToken(loginToken) ? memberLoginRepository.findByTokenHash(MemberTokens.sha256(loginToken)).orElse(null)
                : null;
        if(login == null || !login.getMemberId().equals(memberId) || memberRepository.lockForUpdate(memberId).isEmpty()){
            return Subscribed.GONE;
        }
        pushSubscriptionRepository.deleteByEndpoint(endpoint);
        List<PushSubscription> mine = pushSubscriptionRepository.findByMemberIdOrderByIdAsc(memberId);
        for(int i = 0; i <= mine.size() - PushSubscription.MAX_PER_MEMBER; i++){
            pushSubscriptionRepository.delete(mine.get(i));
        }
        String device = DeviceNames.of(userAgent);
        if(device.length() > 60){
            device = device.substring(0 , 60);
        }
        PushSubscription saved = pushSubscriptionRepository.save(new PushSubscription(memberId , login.getId() , endpoint , p256dh , auth , device ,
                Instant.now()));
        log.info("Push subscription saved: memberId={}, subscriptionId={}" , memberId , saved.getId());
        return Subscribed.OK;
    }

    // 이 기기 끊기 (회원의 것만 지운다)
    @Transactional
    public void unsubscribe(Long memberId , String endpoint){
        if(endpoint != null && pushSubscriptionRepository.deleteOf(memberId , endpoint) > 0){
            log.info("Push subscription removed by member: memberId={}" , memberId);
        }
    }

    // 시험 알림: 회원의 기기 모두에 지금 숫자로 보낸다. 보낸 기기 수 (하루 한도를 넘었으면 -1)
    // 요청마다 15초가 한도라 이 화면의 요청도 그 안에 끝난다
    public int sendTest(Long memberId){
        LocalDate today = MealDay.today();
        TestCount count = testCounts.compute(memberId , (id , old) -> (old == null || !old.day().equals(today)) ? new TestCount(today , 1)
                : new TestCount(today , old.count() + 1));
        if(count.count() > TESTS_PER_DAY){
            return -1;
        }
        boolean hide = mealReminderRepository.findById(memberId).map(MealReminder::isHideNumbers).orElse(false);
        ReminderMessage message = numbersFor(memberId , hide , null , MealDay.currentDay());
        return deliver(memberId , message , Duration.ofMinutes(10)).join();
    }

    // 그날 그 끼니를 이미 보냈는지
    boolean alreadySent(Long memberId , Meal meal , LocalDate day){
        return mealReminderSendRepository.existsByMemberIdAndMealAndSentOn(memberId , meal , day);
    }

    // 끼니 알림 하나를 보낼 차례를 잡는다: 오늘 이 끼니를 보낸 기록을 넣는다. 이미 있으면 false (다른 앱이 먼저 잡았거나 이미 보냈다)
    boolean claim(Long memberId , Meal meal , LocalDate day){
        try{
            transactionTemplate.executeWithoutResult(status -> mealReminderSendRepository.saveAndFlush(new MealReminderSend(memberId , meal , day ,
                    Instant.now())));
            return true;
        }catch(DataIntegrityViolationException e){
            return false;
        }
    }

    // 끼니 알림의 글 (숫자를 숨기면 끼니만). day: 그 끼니의 먹은 날 (그날 지금까지의 칼로리를 쓴다)
    ReminderMessage messageFor(Long memberId , Meal meal , boolean hideNumbers , LocalDate day){
        return numbersFor(memberId , hideNumbers , meal , day);
    }

    // 그날 지금까지의 칼로리와 권장량, 모자란 것 한 줄 (피드 맨 위 한 줄과 내 기록과 같은 계산). meal이 null이면 시험 알림
    private ReminderMessage numbersFor(Long memberId , boolean hideNumbers , Meal meal , LocalDate day){
        int kcal = 0;
        Integer targetKcal = null;
        String targetName = null;
        DayCompare compare = null;
        if(!hideNumbers){
            MyDayWithTarget today = bodyService.dayWithTarget(memberId , day);
            kcal = today.day().totalKcal().setScale(0 , RoundingMode.HALF_EVEN).intValue();
            DailyTarget target = today.target().target();
            if(target != null){
                targetKcal = target.kcal();
                targetName = target.kcalName();
                compare = DayCompare.of(today.day() , target);
            }
        }
        if(meal == null){
            return ReminderMessage.test(hideNumbers , kcal , targetKcal , targetName , compare);
        }
        return ReminderMessage.meal(meal , hideNumbers , kcal , targetKcal , targetName , compare);
    }

    // 회원의 기기 모두에 보낸다. 기다리지 않고 돌아오고, 다 끝나면 보낸 기기 수가 채워진다
    // 켠 로그인이 끝난 기기는 보내지 않고 지운다. 푸시 서버가 "없는 자리"(404, 410)라고 답한 기기는 지운다 (앱을 지웠거나 알림을 끔).
    // 이어서 MAX_FAILURES번 보내지 못한 기기도 지운다 (열쇠를 바꿔 403이 나는 기기 등)
    CompletableFuture<Integer> deliver(Long memberId , ReminderMessage message , Duration ttl){
        Instant now = Instant.now();
        List<CompletableFuture<Boolean>> sends = new ArrayList<>();
        for(PushSubscription subscription : pushSubscriptionRepository.findByMemberIdOrderByIdAsc(memberId)){
            if(!loginAlive(subscription , now)){
                transactionTemplate.executeWithoutResult(status -> pushSubscriptionRepository.deleteOne(subscription.getId()));
                log.info("Push subscription removed, login ended: memberId={}, subscriptionId={}" , memberId , subscription.getId());
                continue;
            }
            sends.add(pushSender.send(subscription , message , ttl).thenApply(outcome -> record(subscription , outcome)));
        }
        return CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new))
                .thenApply(done -> (int) sends.stream().filter(CompletableFuture::join).count());
    }

    // 보낸 결과를 기기 줄에 적는다. 보냈으면 true
    private boolean record(PushSubscription subscription , PushSender.Outcome outcome){
        Long id = subscription.getId();
        switch(outcome){
            case SENT -> transactionTemplate.executeWithoutResult(status -> pushSubscriptionRepository.markSent(id , Instant.now()));
            case GONE -> {
                transactionTemplate.executeWithoutResult(status -> pushSubscriptionRepository.deleteOne(id));
                log.info("Push subscription gone, removed: memberId={}, subscriptionId={}" , subscription.getMemberId() , id);
            }
            case FAILED -> {
                Integer removed = transactionTemplate.execute(status -> {
                    pushSubscriptionRepository.markFailed(id);
                    return pushSubscriptionRepository.deleteIfFailing(id , PushSubscription.MAX_FAILURES);
                });
                if(removed != null && removed > 0){
                    log.info("Push subscription failing, removed: memberId={}, subscriptionId={}" , subscription.getMemberId() , id);
                }
            }
        }
        return outcome == PushSender.Outcome.SENT;
    }

    // 이 기기에서 알림을 켠 로그인이 아직 살아 있는지 (로그아웃, 다른 기기 로그아웃, 비밀번호 바꾸기는 로그인 줄을 지운다)
    private boolean loginAlive(PushSubscription subscription , Instant now){
        Long loginId = subscription.getLoginId();
        if(loginId == null){
            return false;
        }
        return memberLoginRepository.findById(loginId)
                .filter(login -> login.getMemberId().equals(subscription.getMemberId()) && login.getExpiresAt().isAfter(now))
                .isPresent();
    }

    // base64url 글자가 그 길이의 바이트인지 (p256dh는 65바이트로 0x04로 시작하는 점, auth는 16바이트)
    private static boolean isKey(String text , int length){
        if(text == null || text.length() > 100){
            return false;
        }
        try{
            byte[] bytes = Base64.getUrlDecoder().decode(text);
            return bytes.length == length && (length != 65 || bytes[0] == 0x04);
        }catch(IllegalArgumentException e){
            return false;
        }
    }
}
