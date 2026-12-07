package com.sky.interceptor;

import com.sky.constant.JwtClaimsConstant;
import com.sky.context.BaseContext;
import com.sky.properties.JwtProperties;
import com.sky.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * jwt令牌校验的拦截器
 */
@Component
@Slf4j
public class JwtTokenUserInterceptor implements HandlerInterceptor {

    @Autowired
    private JwtProperties jwtProperties;

    /**
     * 校验jwt
     *
     * @param request
     * @param response
     * @param handler
     * @return
     * @throws Exception
     */
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        //判断当前拦截到的是Controller的方法还是其他资源
        if (!(handler instanceof HandlerMethod)) {
            //当前拦截到的不是动态方法，直接放行
            return true;
        }

        //1、从请求头中获取令牌
        String token = request.getHeader(jwtProperties.getUserTokenName());

        //2、校验令牌
        try {
            log.info("jwt校验:{}", token);
            Claims claims;
            try {
                // 先尝试用用户端密钥解析
                claims = JwtUtil.parseJWT(jwtProperties.getUserSecretKey(), token);
            } catch (Exception e) {
                // 如果失败，尝试用管理端密钥解析（兼容管理端测试 AI）
                log.info("用户端密钥解析失败，尝试管理端密钥...");
                claims = JwtUtil.parseJWT(jwtProperties.getAdminSecretKey(), token);
            }
            
            Long userId = null;
            if (claims.get(JwtClaimsConstant.USER_ID) != null) {
                userId = Long.valueOf(claims.get(JwtClaimsConstant.USER_ID).toString());
            } else if (claims.get(JwtClaimsConstant.EMP_ID) != null) {
                userId = Long.valueOf(claims.get(JwtClaimsConstant.EMP_ID).toString());
                log.info("管理端用户访问用户端接口，自动映射 ID：{}", userId);
            }

            if (userId != null) {
                log.info("当前操作者id：{}", userId);
                BaseContext.setCurrentId(userId);
                return true;
            }
            
            response.setStatus(401);
            return false;
        } catch (Exception ex) {
            //4、不通过，响应401状态码
            response.setStatus(401);
            return false;
        }
    }
}
