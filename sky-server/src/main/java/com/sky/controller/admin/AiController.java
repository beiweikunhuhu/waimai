package com.sky.controller.admin;

import com.sky.dto.AiChatDTO;
import com.sky.result.Result;
import com.sky.service.AiService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController("adminAiController")
@RequestMapping("/admin/ai")
@Slf4j
@Api(tags = "AI 智能助手相关接口(管理端)")
public class AiController {

    @Autowired
    private AiService aiService;

    @PostMapping("/chat")
    @ApiOperation("AI 智能对话")
    public Result<String> chat(@RequestBody AiChatDTO aiChatDTO) {
        log.info("管理端 AI 对话请求: {}", aiChatDTO);
        String response = aiService.adminChat(aiChatDTO);
        return Result.success(response);
    }

    @GetMapping("/history")
    @ApiOperation("获取 AI 对话历史")
    public Result<List<Map<String, Object>>> getHistory() {
        return Result.success(aiService.getHistory("ADMIN"));
    }

    @DeleteMapping("/history")
    @ApiOperation("清除 AI 对话历史")
    public Result<String> clearHistory() {
        aiService.clearHistory("ADMIN");
        return Result.success("对话历史已清除");
    }
}