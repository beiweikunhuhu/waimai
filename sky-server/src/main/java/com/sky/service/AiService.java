package com.sky.service;

import com.sky.dto.AiChatDTO;
import java.util.List;
import java.util.Map;

public interface AiService {
    /**
     * 用户端 AI 智能对话 (下单、退款、客服)
     * @param aiChatDTO
     * @return
     */
    String userChat(AiChatDTO aiChatDTO);

    /**
     * 管理端 AI 智能助手 (营业分析、管理订单、管理菜品)
     * @param aiChatDTO
     * @return
     */
    String adminChat(AiChatDTO aiChatDTO);

    /**
     * 获取对话历史记录
     * @param type USER 或 ADMIN
     * @return
     */
    List<Map<String, Object>> getHistory(String type);

    /**
     * 清除对话历史记录
     * @param type USER 或 ADMIN
     */
    void clearHistory(String type);
}
