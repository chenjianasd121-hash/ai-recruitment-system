package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import com.example.aimatch.service.ConversationService;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/conversations")
public class ConversationController {
    private final ConversationService conversationService;

    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @GetMapping
    public ApiResponse<PageData<Map<String, Object>>> list(@RequestHeader(value = "Authorization", required = false) String auth,
                                                           @RequestParam(defaultValue = "1") int pageNum,
                                                           @RequestParam(defaultValue = "20") int pageSize) {
        return ApiResponse.ok(conversationService.conversations(auth, pageNum, pageSize));
    }

    @GetMapping("/{conversationId}/messages")
    public ApiResponse<PageData<Map<String, Object>>> messages(@RequestHeader(value = "Authorization", required = false) String auth,
                                                               @PathVariable String conversationId,
                                                               @RequestParam(defaultValue = "1") int pageNum,
                                                               @RequestParam(defaultValue = "50") int pageSize,
                                                               @RequestParam(defaultValue = "true") boolean markRead) {
        return ApiResponse.ok(conversationService.conversationMessages(auth, conversationId, pageNum, pageSize, markRead));
    }

    @PatchMapping("/{conversationId}/read")
    public ApiResponse<Boolean> markRead(@RequestHeader(value = "Authorization", required = false) String auth,
                                         @PathVariable String conversationId) {
        return ApiResponse.message("已读成功", conversationService.markRead(auth, conversationId));
    }

    @PostMapping("/{conversationId}/messages")
    public ApiResponse<Map<String, Object>> send(@RequestHeader(value = "Authorization", required = false) String auth,
                                                 @PathVariable String conversationId,
                                                 @RequestBody Map<String, Object> body) {
        return ApiResponse.message("发送成功", conversationService.sendMessage(auth, conversationId, body));
    }

    @PostMapping(value = "/{conversationId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> uploadAttachment(@RequestHeader(value = "Authorization", required = false) String auth,
                                                             @PathVariable String conversationId,
                                                             @RequestParam("file") MultipartFile file) throws IOException {
        return ApiResponse.message("上传成功", conversationService.uploadAttachment(auth, conversationId, file));
    }
}
