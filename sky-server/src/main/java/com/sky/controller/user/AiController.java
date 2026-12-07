package com.sky.controller.user;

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

@RestController
@RequestMapping("/user/ai")
@Slf4j
@Api(tags = "AI 智能客服相关接口(用户端)")
public class AiController {

    @Autowired
    private AiService aiService;

    @PostMapping("/chat")
    @ApiOperation("AI 智能对话")
    public Result<String> chat(@RequestBody AiChatDTO aiChatDTO) {
        log.info("用户端 AI 对话请求: {}", aiChatDTO);
        String response = aiService.userChat(aiChatDTO);
        return Result.success(response);
    }

    @GetMapping("/history")
    @ApiOperation("获取 AI 对话历史")
    public Result<List<Map<String, Object>>> getHistory() {
        return Result.success(aiService.getHistory("USER"));
    }

    @DeleteMapping("/history")
    @ApiOperation("清除 AI 对话历史")
    public Result<String> clearHistory() {
        aiService.clearHistory("USER");
        return Result.success("对话历史已清除");
    }
}