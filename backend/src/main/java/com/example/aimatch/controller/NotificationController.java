package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/notifications")
public class NotificationController {
    @GetMapping
    public ApiResponse<PageData<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                           @RequestParam(defaultValue = "20") int pageSize) {
        return ApiResponse.ok(PageData.fromList(List.of(), pageNum, pageSize));
    }

    @PatchMapping("/{id}/read")
    public ApiResponse<Boolean> markRead(@PathVariable String id) {
        return ApiResponse.message("操作成功", true);
    }
}
