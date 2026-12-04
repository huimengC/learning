package com.hmdp.message;

import com.hmdp.utils.UserHolder;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Existing hm login token determines whose online messages this connection can receive. */
@RestController
@RequestMapping("/messages")
public class MessageController {
    private final MessagePushService push;
    public MessageController(MessagePushService push) { this.push = push; }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return push.connect(UserHolder.getUser().getId());
    }
}
