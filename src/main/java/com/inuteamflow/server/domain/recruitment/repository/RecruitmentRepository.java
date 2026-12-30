package com.inuteamflow.server.domain.recruitment.repository;

import com.inuteamflow.server.domain.infoPost.entity.InfoPost;
import com.inuteamflow.server.domain.recruitment.entity.Recruitment;
import com.inuteamflow.server.domain.team.entity.Team;
import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.global.enums.Category;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface RecruitmentRepository extends JpaRepository<Recruitment, Long> {

    @Query(
            value = "SELECT r FROM Recruitment r LEFT JOIN FETCH r.infoPost WHERE r.recruiter = :user",
            countQuery = "SELECT COUNT(r) FROM Recruitment r WHERE r.recruiter = :user")
    Page<Recruitment> findAllByRecruiter(@Param("user") User user, Pageable pageable);

    @Query(
            value = "SELECT r FROM Recruitment r LEFT JOIN FETCH r.infoPost ip "
                    + "WHERE (:category IS NULL OR r.category = :category) "
                    + "AND (:keyword IS NULL OR r.title LIKE %:keyword% OR ip.title LIKE %:keyword%)",
            countQuery = "SELECT COUNT(r) FROM Recruitment r LEFT JOIN r.infoPost ip "
                    + "WHERE (:category IS NULL OR r.category = :category) "
                    + "AND (:keyword IS NULL OR r.title LIKE %:keyword% OR ip.title LIKE %:keyword%)")
    Page<Recruitment> search(@Param("category") Category category, @Param("keyword") String keyword, Pageable pageable);

    List<Recruitment> findAllByTeam(Team team);

    // 생성 시각이 같으면 ID 역순으로 페이지 경계를 고정한다.
    Page<Recruitment> findAllByInfoPostOrderByCreatedAtDescRecruitmentIdDesc(InfoPost infoPost, Pageable pageable);

    long countByInfoPost(InfoPost infoPost);

    @Query("""
            SELECT r.infoPost.infoPostId, COUNT(r)
            FROM Recruitment r
            WHERE r.infoPost IN :infoPosts
            GROUP BY r.infoPost.infoPostId
            """)
    List<Object[]> countByInfoPosts(@Param("infoPosts") List<InfoPost> infoPosts);

    @Modifying
    @Query("DELETE FROM Recruitment r WHERE r.recruiter = :recruiter")
    void deleteByRecruiter(@Param("recruiter") User recruiter);

    @Modifying
    @Query("UPDATE Recruitment r SET r.infoPost = null WHERE r.infoPost.createdBy = :userId")
    void clearInfoPostByCreatedBy(@Param("userId") Long userId);
}
