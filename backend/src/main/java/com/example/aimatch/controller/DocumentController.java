package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import com.example.aimatch.service.DocumentService;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping({"/document", "/documents"})
public class DocumentController {
    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @PostMapping(value = {"/upload", ""}, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> upload(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @RequestParam("file") MultipartFile file,
                                                   @RequestParam("documentType") String documentType,
                                                   @RequestParam(value = "title", required = false) String title) throws IOException {
        return ApiResponse.message("上传成功", documentService.upload(auth, file, documentType, title));
    }

    @PostMapping("/{documentId}/parse")
    public ApiResponse<Map<String, Object>> parse(@RequestHeader(value = "Authorization", required = false) String auth,
                                                  @PathVariable("documentId") Long documentId) throws IOException {
        return ApiResponse.message("解析任务已启动", documentService.parse(auth, documentId));
    }

    @PostMapping("/{documentId}/parse/cancel")
    public ApiResponse<Map<String, Object>> cancelParse(@RequestHeader(value = "Authorization", required = false) String auth,
                                                        @PathVariable("documentId") Long documentId) {
        return ApiResponse.message("解析已取消", documentService.cancelParse(auth, documentId));
    }

    @GetMapping({"/{documentId}/status", "/{documentId}"})
    public ApiResponse<Map<String, Object>> status(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @PathVariable("documentId") Long documentId) {
        return ApiResponse.ok(documentService.detail(auth, documentId));
    }
    
    @GetMapping("/{documentId}/result")
    public ApiResponse<Map<String, Object>> result(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @PathVariable("documentId") Long documentId) {
        return ApiResponse.ok(documentService.detail(auth, documentId));
    }

    @GetMapping("/my")
    public ApiResponse<PageData<Map<String, Object>>> my(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @RequestParam(defaultValue = "1") int pageNum,
                                                         @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(documentService.myDocuments(auth, pageNum, pageSize));
    }

    @DeleteMapping("/{documentId}")
    public ApiResponse<Boolean> delete(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable("documentId") Long documentId) {
        return ApiResponse.message("删除成功", documentService.delete(auth, documentId));
    }
}
