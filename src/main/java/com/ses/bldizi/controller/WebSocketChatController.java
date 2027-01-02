package com.ses.bldizi.controller;

import com.ses.bldizi.model.Message;
import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.MessageRepository;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.service.WebPushService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Controller
public class WebSocketChatController {

    private static final Logger logger = LoggerFactory.getLogger(WebSocketChatController.class);

    private final MessageRepository messageRepository;
    private final PersonRepository personRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final WebPushService webPushService;

    public WebSocketChatController(MessageRepository messageRepository,
                                   PersonRepository personRepository,
                                   SimpMessagingTemplate messagingTemplate,
                                   WebPushService webPushService) {
        this.webPushService = webPushService;
        this.messageRepository = messageRepository;
        this.personRepository = personRepository;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/chat.send")
    public void sendWebSocketMessage(Map<String, String> payload, SimpMessageHeaderAccessor headerAccessor) {
        Map<String, Object> sessionAttributes = headerAccessor.getSessionAttributes();
        if (sessionAttributes == null || !sessionAttributes.containsKey("userId")) {
            return; // Unauthorized
        }

        try {
            UUID senderId = UUID.fromString(sessionAttributes.get("userId").toString());
            String senderNickname = sessionAttributes.get("nickname").toString();

            String receiverNickname = payload.get("receiverNickname");
            String content = payload.get("content");

            if (content == null || content.trim().isEmpty() || content.length() > 400) {
                return; // Invalid content
            }

            Optional<Person> sender = personRepository.findById(senderId);
            if (sender.isEmpty() || sender.get().isBanned() || sender.get().isDeleted()) {
                return;
            }

            Optional<Person> receiver = personRepository.findByNicknameOrEmail(receiverNickname);
            if (receiver.isEmpty() || !receiver.get().isAllowMessages() || receiver.get().isBanned() || receiver.get().isDeleted()) {
                return; // Receiver not found, banned, deleted or blocked messages
            }

            if (messageRepository.isBlocked(senderId, receiver.get().getId())) {
                return; // User is blocked
            }

            String canonicalReceiver = receiver.get().getNickname();

            // Save to database and retrieve the freshly created Message directly with exact ID and timestamp
            Message savedMessage = messageRepository.sendMessage(senderId, receiver.get().getId(), content);
            savedMessage.setSenderNickname(senderNickname);
            savedMessage.setReceiverNickname(canonicalReceiver);
            savedMessage.setSenderRole(sessionAttributes.get("role") != null ? sessionAttributes.get("role").toString() : null);
            savedMessage.setReceiverRole(receiver.get().getRole());
            savedMessage.setSenderVerified(Boolean.TRUE.equals(sessionAttributes.get("isVerified")));
            savedMessage.setReceiverVerified(receiver.get().isVerified());

            // Publish message to both receiver and sender topics directly
            messagingTemplate.convertAndSend("/topic/messages/" + canonicalReceiver, savedMessage);
            messagingTemplate.convertAndSend("/topic/messages/" + senderNickname, savedMessage);

            // Send background Web Push notification if receiver is offline or has site closed
            webPushService.sendPushAsync(canonicalReceiver, senderNickname, content,
                    "/messages?user=" + senderNickname, "msg_" + senderNickname);
        } catch (Exception e) {
            logger.error("Error processing WebSocket send message: {}", e.getMessage(), e);
        }
    }

    @MessageMapping("/chat.read")
    public void readWebSocketMessage(Map<String, String> payload, SimpMessageHeaderAccessor headerAccessor) {
        Map<String, Object> sessionAttributes = headerAccessor.getSessionAttributes();
        if (sessionAttributes == null || !sessionAttributes.containsKey("userId")) {
            return; // Unauthorized
        }

        try {
            UUID myId = UUID.fromString(sessionAttributes.get("userId").toString());
            String myNickname = sessionAttributes.get("nickname").toString();
            String otherNickname = payload.get("otherNickname");

            if (otherNickname == null || otherNickname.trim().isEmpty()) {
                return;
            }

            Optional<Person> otherUser = personRepository.findByNicknameOrEmail(otherNickname);
            if (otherUser.isPresent()) {
                // Mark all unread messages from otherUser to me as read
                messageRepository.markAsRead(otherUser.get().getId(), myId);

                // Send real-time read event notification to the other user's topic
                Object readEventPayload = Map.of(
                        "type", "READ_EVENT",
                        "readBy", myNickname
                );
                String canonicalOther = otherUser.get().getNickname();
                messagingTemplate.convertAndSend("/topic/messages/" + canonicalOther, readEventPayload);
            }
        } catch (Exception e) {
            logger.error("Error processing WebSocket read status: {}", e.getMessage(), e);
        }
    }
}
