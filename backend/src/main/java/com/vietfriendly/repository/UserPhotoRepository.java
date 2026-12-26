package com.vietfriendly.repository;

import com.vietfriendly.entity.UserPhoto;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface UserPhotoRepository extends JpaRepository<UserPhoto, Long> {
    List<UserPhoto> findByUserIdInOrderByPrimaryPhotoDescCreatedAtAscIdAsc(List<Long> ids);
    List<UserPhoto> findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(Long userId);
    long countByUserId(Long userId);
}
