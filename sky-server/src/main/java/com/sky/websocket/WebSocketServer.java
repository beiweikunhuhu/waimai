package com.sky.websocket;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

@Component
public class WebSocketServer extends TextWebSocketHandler {

    private static Map<String, WebSocketSession> sessionMap = new HashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String uri = session.getUri().getPath();
        String sid = uri.startsWith("/") ? uri.substring(1) : uri;
        System.out.println("客户端：" + sid + "建立连接");
        sessionMap.put(sid, session);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String uri = session.getUri().getPath();
        String sid = uri.startsWith("/") ? uri.substring(1) : uri;
        System.out.println("收到来自客户端：" + sid + "的信息:" + message.getPayload());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        String uri = session.getUri().getPath();
        String sid = uri.startsWith("/") ? uri.substring(1) : uri;
        System.out.println("连接断开:" + sid);
        sessionMap.remove(sid);
    }

    public void sendToAllClient(String message) {
        Collection<WebSocketSession> sessions = sessionMap.values();
        for (WebSocketSession session : sessions) {
            try {
                session.sendMessage(new TextMessage(message));
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

}
