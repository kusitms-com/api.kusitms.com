package com.kusitms.website.domain.email.repository;

import com.kusitms.website.domain.email.entity.Email;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface EmailRepository extends JpaRepository<Email, Long> {
    // 정규화 이전에 저장된 대소문자 혼합 이메일과도 중복을 판별한다.
    boolean existsByEmailIgnoreCase(String email);

    List<Email> findAllByOrderByIdDesc();

    // 이미 삭제된 ID여도 예외 없이 넘어간다.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Email e where e.id in :ids")
    void deleteByEmailIds(@Param("ids") Collection<Long> ids);
}
