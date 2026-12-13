package backend.post.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import backend.analysis.model.entity.AnalysisStatus;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.entity.PostVisibility;
import lombok.RequiredArgsConstructor;

// 사진 주소(/images/파일이름)로 이 사진을 내줘도 되는지 정한다 (JM-95)
// 사이트에 보이는 글의 사진만 내준다. 아래 셋은 내주지 않는다 (ImageController가 404):
// - 지운 글(작성자 삭제, 운영자 삭제)의 사진. 글 화면이 404인데 사진만 열리면 안 된다
// - 사진을 가린 글(JM-80, Post.isPhotoHeld)의 사진. 피드와 글 화면이 가린 사진을 주소로는 열 수 있었다
// - 어느 글의 사진도 아닌 파일
// 나만 보기 글(JM-115)의 사진은 글쓴 회원에게만 내준다. 공개 글인지 나만 보기 글인지는 같은 한 문장으로 함께 읽는다
// 운영자는 관리자 화면에서 /admin/images/파일이름 으로 본다 (ImageController)
//
// 사진 요청마다 부르므로 가볍게 한다
// - JdbcTemplate으로 한 문장만 보낸다 (트랜잭션 없이, autocommit). 트랜잭션을 열면 여닫는 문장이 더 간다 (PageFlowRecorder와 같은 까닭)
// - 본 사진 이름과 썸네일 이름 둘(600, 400)에 색인이 있다 (Post의 @Table). MySQL은 세 색인을 함께 쓴다 (index_merge)
// - 글을 엔티티로 읽지 않고 정하는 데 필요한 세 값만 읽는다
// 둘째 장부터의 사진 (JM-56, post_photos)은 그 사진의 글을 따른다: 글에서 찾지 못한 이름만 사진 표에서 한 번 더 찾는다
// → 첫 장과 썸네일(대부분의 요청)은 예전처럼 한 문장이고, 둘째 장부터와 어느 글의 사진도 아닌 파일만 한 문장 더 간다
@Component
@RequiredArgsConstructor
public class PhotoVisibility {

    // 분석 기록은 글과 번호가 같다 (food_analyses.post_id). 분석 기록이 없는 옛날 글도 찾게 LEFT JOIN
    // 사진 이름은 저장할 때마다 새로 만든 무작위 이름(UUID)이라 한 글에만 있다 → 한 줄만 읽는다
    private static final String FIND = "SELECT p.status, p.photo_approved_at, a.status, p.visibility, p.member_id FROM posts p"
            + " LEFT JOIN food_analyses a ON a.post_id = p.id WHERE p.image_key = ? OR p.thumbnail_key = ?"
            + " OR p.small_thumbnail_key = ? LIMIT 1";

    // 둘째 장부터의 사진 (JM-56): 사진 표의 이름 색인(idx_post_photos_image_key)으로 글 번호를 찾고, 위와 같은 값을 읽는다
    private static final String FIND_EXTRA = "SELECT p.status, p.photo_approved_at, a.status, p.visibility, p.member_id FROM post_photos ph"
            + " JOIN posts p ON p.id = ph.post_id LEFT JOIN food_analyses a ON a.post_id = p.id WHERE ph.image_key = ? LIMIT 1";

    private final JdbcTemplate jdbcTemplate;

    // 사진 하나를 누구에게 내줄지 (JM-115)
    // shown: 사이트에 보이는 글의 사진인지 (지운 글, 가린 글, 어느 글의 사진도 아닌 파일이면 false)
    // ownerOnly: 나만 보기 글의 사진이면 글쓴 회원의 번호, 공개 글이면 null
    public record Access(boolean shown , Long ownerOnly) {

        static final Access NONE = new Access(false , null);

        // 누구에게나 내주는 사진 (브라우저가 1년 동안 저장해도 되는 사진)
        public boolean isPublic(){
            return shown && ownerOnly == null;
        }

        // 글쓴 회원에게만 내주는 사진인지 (나만 보기 글의 사진). 이때만 로그인을 찾는다
        public boolean isOwnerOnly(){
            return shown && ownerOnly != null;
        }

        // 나만 보기 글의 사진이고, 보는 사람이 그 글을 쓴 회원인지 (memberId: 로그인하지 않았으면 null)
        public boolean isOwnedBy(Long memberId){
            return shown && ownerOnly != null && ownerOnly.equals(memberId);
        }
    }

    // key: 사진 파일 이름 (모양은 ImageController가 먼저 확인한다). 본 사진이든 두 썸네일이든 같은 글의 기준을 따른다
    public Access check(String key){
        List<Access> found = jdbcTemplate.query(FIND , PhotoVisibility::accessOf , key , key , key);
        if(found.isEmpty()){
            // 첫 장의 이름이 아니면 둘째 장부터의 사진인지 본다 (JM-56)
            found = jdbcTemplate.query(FIND_EXTRA , PhotoVisibility::accessOf , key);
        }
        return found.isEmpty() ? Access.NONE : found.get(0);
    }

    // 읽은 한 줄(글 상태, 올린 시각, 분석 상태, 공개, 회원 번호)로 누구에게 내줄지 정한다. 두 문장이 같은 칸을 같은 차례로 읽는다
    private static Access accessOf(ResultSet row , int rowNum) throws SQLException{
        if(!isPublic(row.getString(1) , row.getTimestamp(2) , row.getString(3))){
            return Access.NONE;
        }
        // 나만 보기 글인데 회원 번호가 없는 일은 없다 (탈퇴하면 나만 보기 글은 지운다). 그래도 있으면 아무에게도 내주지 않는다
        if(PostVisibility.PRIVATE.name().equals(row.getString(4))){
            long memberId = row.getLong(5);
            return row.wasNull() ? Access.NONE : new Access(true , memberId);
        }
        return new Access(true , null);
    }

    // 글 상태, 운영자가 사진을 올린 시각(없으면 null), 분석 상태(분석 기록이 없으면 null)로 정한다
    static boolean isPublic(String postStatus , Timestamp photoApprovedAt , String analysisStatus){
        if(!PostStatus.ACTIVE.name().equals(postStatus)){
            return false;
        }
        AnalysisStatus analysis = analysisStatus == null ? null : AnalysisStatus.valueOf(analysisStatus);
        return !Post.isPhotoHeld(analysis , photoApprovedAt == null ? null : photoApprovedAt.toInstant());
    }
}
