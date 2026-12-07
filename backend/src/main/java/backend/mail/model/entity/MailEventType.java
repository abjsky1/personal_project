package backend.mail.model.entity;

// SES가 우편함(SQS)에 넣어 주는 알림의 종류 (JM-114). 구성 세트 macros-mail에서 이 넷만 고른다 (기획서 20.7)
public enum MailEventType {

    // 반송: 없는 주소, 받는 쪽이 영영 거절, 금지 목록이라 SES가 보내지 않음 (SES 콘솔의 "하드 바운스")
    BOUNCE("Bounce" , "반송"),
    // 받은 사람이 스팸 신고 (SES 콘솔의 "수신 거부". Gmail은 신고를 알려 주지 않는다)
    COMPLAINT("Complaint" , "스팸 신고"),
    // 받는 쪽 메일 서버에 닿음. 닿기까지 걸린 시간을 남긴다 (SES 콘솔의 "전달")
    DELIVERY("Delivery" , "전달"),
    // 받는 쪽 사정으로 늦어지는 중. SES가 다시 보내 본다 (SES 콘솔의 "전달 지연")
    DELAY("DeliveryDelay" , "늦어짐");

    // 알림 JSON의 eventType 값
    private final String sesName;
    // 관리자 화면에 보이는 이름
    private final String label;

    MailEventType(String sesName , String label){
        this.sesName = sesName;
        this.label = label;
    }

    public String getLabel(){
        return label;
    }

    // 알림의 eventType으로 찾는다. 고르지 않은 종류(Send, Open 등)면 null
    public static MailEventType fromSes(String eventType){
        for(MailEventType type : values()){
            if(type.sesName.equals(eventType)){
                return type;
            }
        }
        return null;
    }
}
