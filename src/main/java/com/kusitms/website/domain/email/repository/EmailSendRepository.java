package com.kusitms.website.domain.email.repository;

import com.kusitms.website.domain.email.entity.EmailSend;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EmailSendRepository extends JpaRepository<EmailSend, Long> {
    List<EmailSend> findAllByOrderByIdDesc();
}
