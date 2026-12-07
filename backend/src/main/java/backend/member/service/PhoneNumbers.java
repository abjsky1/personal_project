package backend.member.service;

import java.util.regex.Pattern;

// 휴대폰 번호 (계정 화면, 기획서 20.9의 members.phone): 하이픈과 빈칸을 빼고 숫자만 저장하고, 화면에 보일 때 하이픈을 넣는다
// 확인하지 않은 번호라 모양만 본다 (문자 인증은 나중, 운영자 결정 12-04)
public final class PhoneNumbers {

    // 칸에 넣을 수 있는 글자: 숫자, 하이픈, 빈칸. 비워 두면 번호를 지운다
    public static final String INPUT = "[0-9\\- ]{0,20}";

    // 숫자만 남긴 뒤의 모양: 010, 011, 016, 017, 018, 019로 시작하는 10 ~ 11자리
    private static final Pattern MOBILE = Pattern.compile("01[016789][0-9]{7,8}");

    private PhoneNumbers(){
    }

    // 숫자만 남긴다. 숫자가 하나도 없으면 null (번호 지우기)
    public static String digitsOf(String input){
        if(input == null){
            return null;
        }
        String digits = input.replaceAll("[^0-9]" , "");
        return digits.isEmpty() ? null : digits;
    }

    // 비었거나 휴대폰 번호 모양이면 true
    public static boolean valid(String input){
        String digits = digitsOf(input);
        return digits == null || MOBILE.matcher(digits).matches();
    }

    // 01012345678 → 010-1234-5678, 0161234567 → 016-123-4567
    public static String format(String digits){
        if(digits == null){
            return "";
        }
        if(digits.length() == 11){
            return digits.substring(0 , 3) + "-" + digits.substring(3 , 7) + "-" + digits.substring(7);
        }
        if(digits.length() == 10){
            return digits.substring(0 , 3) + "-" + digits.substring(3 , 6) + "-" + digits.substring(6);
        }
        return digits;
    }
}
