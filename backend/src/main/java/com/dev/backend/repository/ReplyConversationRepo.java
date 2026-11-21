package com.dev.backend.repository;

import com.dev.backend.conversation.ReplyConversation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ReplyConversationRepo extends JpaRepository<ReplyConversation, Long> {
    Optional<ReplyConversation> findByResult_Id(Long resultId);
}
