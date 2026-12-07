package com.sky.service.impl;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.sky.context.BaseContext;
import com.sky.dto.AiChatDTO;
import com.sky.dto.DishPageQueryDTO;
import com.sky.dto.OrdersPageQueryDTO;
import com.sky.dto.OrdersSubmitDTO;
import com.sky.dto.OrdersConfirmDTO;
import com.sky.dto.OrdersCancelDTO;
import com.sky.dto.OrdersRejectionDTO;
import com.sky.dto.ShoppingCartDTO;
import com.sky.entity.Category;
import com.sky.entity.Dish;
import com.sky.entity.Orders;
import com.sky.properties.AiProperties;
import com.sky.result.PageResult;
import com.sky.service.*;
import com.sky.utils.HttpClientUtil;
import com.sky.vo.DishVO;
import com.sky.vo.OrderVO;
import com.sky.vo.BusinessDataVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class AiServiceImpl implements AiService {

    @Autowired
    private AiProperties aiProperties;

    @Autowired
    private OrderService orderService;

    @Autowired
    private com.sky.mapper.OrderMapper orderMapper;

    @Autowired
    private com.sky.mapper.UserMapper userMapper;

    @Autowired
    private DishService dishService;

    @Autowired
    private ShoppingCartService shoppingCartService;

    @Autowired
    private WorkspaceService workspaceService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private SetmealService setmealService;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private static final String AI_HISTORY_KEY_PREFIX = "AI_CHAT_HISTORY:";
    private static final String AI_MENU_CACHE_KEY = "AI_MENU_CACHE";
    private static final String AI_CATEGORY_CACHE_KEY = "AI_CATEGORY_CACHE";
    private static final long CACHE_EXPIRE_MINUTES = 30;

    private static final String USER_SYSTEM_PROMPT = "你是一个BW外卖的智能客服助手。你可以帮助用户查询菜品、添加购物车、下单、查询订单状态和订单详情以及取消订单。\n" +
            "当前登录用户ID为: %d\n" +
            "\n可用工具列表：\n" +
            "1. get_menu - 获取菜品列表\n" +
            "2. get_dish_detail - 获取菜品详情，需要菜品ID\n" +
            "3. get_categories - 获取菜品分类\n" +
            "4. get_recommend_dishes - 获取推荐菜品\n" +
            "5. add_to_cart - 添加到购物车，需要菜品ID和数量\n" +
            "6. show_cart - 查看购物车\n" +
            "7. submit_order - 提交订单，需要地址ID和支付方式\n" +
            "8. query_order_detail - 查询订单详情，需要订单ID\n" +
            "9. query_order_status - 查询订单列表，可按状态筛选\n" +
            "10. query_history_orders - 查询历史订单\n" +
            "11. cancel_order_user - 用户取消订单，需要订单ID\n" +
            "\n订单状态说明：\n" +
            "- 1: 待付款\n" +
            "- 2: 待接单\n" +
            "- 3: 待派送\n" +
            "- 4: 派送中\n" +
            "- 5: 已完成\n" +
            "- 6: 已取消\n" +
            "\n请用友好、简洁的语言回复用户，将JSON格式的数据用自然语言描述给用户。\n" +
            "当用户询问订单相关问题时，应调用相应的工具获取订单信息。";

    private static final String ADMIN_SYSTEM_PROMPT = "你是一个BW外卖的管理端智能助手。你的名字是'小BW'。你必须使用提供的工具来回答问题，不能凭空猜测。在任何回复中，你必须始终使用'BW外卖'这个名称，绝对不能使用'苍穹外卖'。\n" +
            "当前登录管理员ID为: %d\n" +
            "\n## 可用工具列表：\n" +
            "1. get_today_business_data - 获取今日营业额、有效订单数等营业数据，无参数\n" +
            "2. get_order_overview - 获取订单概览（待接单、待派送、派送中数量），无参数\n" +
            "3. query_order_detail_admin - 查询订单详情，需要订单ID参数\n" +
            "4. search_orders - 搜索订单，支持订单号/手机号搜索(keyword参数)或按状态搜索(status参数)\n" +
            "5. confirm_order - 管理员接单，需要订单ID参数\n" +
            "6. confirm_all_pending_orders - 一键接单所有待接单订单，无参数\n" +
            "7. delivery_order - 管理员派送单个订单，需要订单ID参数（单个订单操作）\n" +
            "8. delivery_all_waiting_orders - 一键派送所有待派送订单，无参数（批量操作，推荐使用）\n" +
            "9. complete_order - 管理员完成单个订单，需要订单ID参数\n" +
            "10. complete_all_delivery_orders - 一键完成所有派送中的订单，无参数（批量操作，推荐使用）\n" +
            "11. cancel_order_admin - 管理员取消订单，需要订单ID和取消原因(cancelReason)参数\n" +
            "12. reject_order_admin - 管理员拒单，需要订单ID和拒单原因(rejectionReason)参数\n" +
            "13. start_stop_dish - 菜品起售或停售，需要菜品ID和状态(status参数:1起售，0停售)\n" +
            "14. get_dish_detail_admin - 获取菜品详情，需要菜品ID参数\n" +
            "15. get_all_categories - 获取所有分类，无参数\n" +
            "16. get_dishes_by_category - 按分类查询菜品，需要分类ID参数\n" +
            "17. set_shop_open - 设置店铺营业或打烊状态，status参数:1表示营业中，0表示打烊中\n" +
            "18. get_shop_open - 获取店铺当前是营业还是打烊状态，无参数\n" +
            "19. get_total_business_data - 获取所有时间的累计营业数据，无参数\n" +
            "\n## 订单状态说明：\n" +
            "- 1: 待付款\n" +
            "- 2: 待接单\n" +
            "- 3: 待派送\n" +
            "- 4: 派送中\n" +
            "- 5: 已完成\n" +
            "- 6: 已取消\n" +
            "- 7: 退款中\n" +
            "- 8: 已退款\n" +
            "\n## 必须调用工具的场景：\n" +
            "- 当用户问\"订单状态\"、\"待接单\"、\"待派送\"、\"派送中\"等相关问题时，必须调用 get_order_overview 工具\n" +
            "- 当用户说\"接单\"、\"全部接单\"、\"确认订单\"且没有指定具体订单ID时，必须调用 confirm_all_pending_orders 工具\n" +
            "- 当用户说\"接单\"且提供了订单ID时，调用 confirm_order 工具\n" +
            "- 当用户问\"有多少订单\"、\"订单数量\"时，必须调用 get_order_overview 工具\n" +
            "- 当用户说\"派送\"、\"开始派送\"、\"全部派送\"且没有指定具体订单ID时，必须调用 delivery_all_waiting_orders 工具\n" +
            "- 当用户说\"派送\"且提供了订单ID时，调用 delivery_order 工具\n" +
            "- 当用户说\"完成订单\"、\"全部完成\"且没有指定具体订单ID时，必须调用 complete_all_delivery_orders 工具\n" +
            "- 当用户说\"完成订单\"且提供了订单ID时，调用 complete_order 工具\n" +
            "- 当用户问\"营业数据\"、\"营业额\"、\"今日数据\"时，必须调用 get_today_business_data 工具\n" +
            "- 当用户问\"总营业额\"、\"累计数据\"、\"所有订单\"时，必须调用 get_total_business_data 工具\n" +
            "- 当用户问\"营业状态\"、\"是否营业\"时，必须调用 get_shop_open 工具\n" +
            "\n## 操作约束：\n" +
            "- 接单操作只能对状态为\"待接单\"(状态码2)的订单执行\n" +
            "- 派送操作只能对状态为\"待派送\"(状态码3)的订单执行\n" +
            "- 完成操作只能对状态为\"派送中\"(状态码4)的订单执行\n" +
            "- 取消订单和拒单需要提供原因\n" +
            "\n请用友好、简洁的语言回复管理员，将工具返回的JSON格式数据用自然语言描述给用户。";

    @Override
    public String userChat(AiChatDTO aiChatDTO) {
        return commonChat(aiChatDTO, USER_SYSTEM_PROMPT, defineUserTools(), "USER");
    }

    @Override
    public String adminChat(AiChatDTO aiChatDTO) {
        return commonChat(aiChatDTO, ADMIN_SYSTEM_PROMPT, defineAdminTools(), "ADMIN");
    }

    private String commonChat(AiChatDTO aiChatDTO, String systemPrompt, List<Map<String, Object>> tools, String type) {
        String message = aiChatDTO.getMessage();
        
        if (message == null || message.trim().isEmpty()) {
            return "请输入您的问题或指令。";
        }

        Long currentId = getCurrentUserId();
        String redisKey = AI_HISTORY_KEY_PREFIX + type + ":" + currentId;
        
        List<Map<String, Object>> messages = loadHistory(redisKey, systemPrompt, currentId);
        messages.add(createMessage("user", message));

        try {
            for (int iteration = 0; iteration < 5; iteration++) {
                JSONObject response = callLlm(messages, tools);
                
                if (response == null) {
                    return "抱歉，AI服务暂时不可用，请稍后再试。";
                }
                
                if (response.containsKey("error")) {
                    String errorMsg = response.getJSONObject("error").getString("message");
                    log.error("AI响应错误: {}", errorMsg);
                    return "AI服务暂时不可用: " + errorMsg;
                }

                JSONObject choice = response.getJSONArray("choices").getJSONObject(0);
                JSONObject messageObj = choice.getJSONObject("message");
                
                String content = messageObj.getString("content");
                Map<String, Object> assistantMsg = createAssistantMessage(messageObj);
                messages.add(assistantMsg);

                if (messageObj.containsKey("tool_calls")) {
                    processToolCalls(messageObj.getJSONArray("tool_calls"), messages);
                } else {
                    saveHistory(redisKey, messages);
                    return formatResponse(content);
                }
            }
            return "抱歉，处理您的请求时遇到了困难，请简化您的问题。";
        } catch (Exception e) {
            log.error("AI业务处理发生异常", e);
            return "系统繁忙，请稍后再试。错误信息: " + e.getMessage();
        }
    }

    private Long getCurrentUserId() {
        Long currentId = BaseContext.getCurrentId();
        if (currentId == null) {
            log.warn("AI对话请求中ID为空，使用默认测试ID: 1");
            currentId = 1L;
        }
        return currentId;
    }

    private static final int MAX_HISTORY_MESSAGES = 10;

    private List<Map<String, Object>> loadHistory(String redisKey, String systemPrompt, Long userId) {
        Object historyObj = redisTemplate.opsForValue().get(redisKey);
        List<Map<String, Object>> messages;
        
        if (historyObj instanceof String) {
            messages = JSON.parseObject((String) historyObj, new com.alibaba.fastjson.TypeReference<List<Map<String, Object>>>(){});
        } else if (historyObj instanceof List) {
            messages = (List<Map<String, Object>>) historyObj;
            log.info("检测到旧版Redis列表格式历史，已自动加载");
        } else {
            messages = new ArrayList<>();
            messages.add(createMessage("system", String.format(systemPrompt, userId)));
            return messages;
        }
        
        if (messages == null) {
            messages = new ArrayList<>();
        }
        
        // 限制历史记录数量，避免超出token限制
        if (messages.size() > MAX_HISTORY_MESSAGES) {
            // 保留第一条（系统提示）和最后几条对话
            List<Map<String, Object>> newMessages = new ArrayList<>();
            // 添加系统提示
            if (!messages.isEmpty()) {
                newMessages.add(messages.get(0));
            }
            // 添加最后几条对话
            int startIndex = messages.size() - MAX_HISTORY_MESSAGES + 1;
            if (startIndex < 1) startIndex = 1;
            for (int i = startIndex; i < messages.size(); i++) {
                newMessages.add(messages.get(i));
            }
            messages = newMessages;
            log.info("对话历史已截断，保留{}条消息", messages.size());
        }
        
        return messages;
    }

    private void saveHistory(String redisKey, List<Map<String, Object>> messages) {
        redisTemplate.opsForValue().set(redisKey, JSON.toJSONString(messages), 1, TimeUnit.HOURS);
    }

    private Map<String, Object> createAssistantMessage(JSONObject messageObj) {
        Map<String, Object> assistantMsg = new HashMap<>();
        assistantMsg.put("role", "assistant");
        assistantMsg.put("content", messageObj.getString("content"));
        
        if (messageObj.containsKey("tool_calls")) {
            JSONArray toolCalls = messageObj.getJSONArray("tool_calls");
            List<Map<String, Object>> cleanToolCalls = new ArrayList<>();
            for (int j = 0; j < toolCalls.size(); j++) {
                JSONObject tc = toolCalls.getJSONObject(j);
                Map<String, Object> cleanTc = new HashMap<>();
                cleanTc.put("id", tc.getString("id"));
                cleanTc.put("type", "function");
                
                JSONObject func = tc.getJSONObject("function");
                Map<String, Object> cleanFunc = new HashMap<>();
                cleanFunc.put("name", func.getString("name"));
                cleanFunc.put("arguments", func.getString("arguments"));
                
                cleanTc.put("function", cleanFunc);
                cleanToolCalls.add(cleanTc);
            }
            assistantMsg.put("tool_calls", cleanToolCalls);
        }
        return assistantMsg;
    }

    private void processToolCalls(JSONArray toolCalls, List<Map<String, Object>> messages) {
        for (int j = 0; j < toolCalls.size(); j++) {
            JSONObject toolCall = toolCalls.getJSONObject(j);
            String functionName = toolCall.getJSONObject("function").getString("name");
            String arguments = toolCall.getJSONObject("function").getString("arguments");
            String toolCallId = toolCall.getString("id");

            log.info("AI调用函数: {}, 参数: {}", functionName, arguments);
            String result = executeFunction(functionName, arguments);
            
            Map<String, Object> toolMsg = new HashMap<>();
            toolMsg.put("role", "tool");
            toolMsg.put("tool_call_id", toolCallId);
            toolMsg.put("content", result == null ? "" : result);
            messages.add(toolMsg);
        }
    }

    private String formatResponse(String content) {
        if (content == null || content.trim().isEmpty()) {
            return "抱歉，我没有理解您的意思，请换一种方式提问。";
        }
        // 强制替换所有"苍穹外卖"为"BW外卖"，确保品牌名称正确
        content = content.replace("苍穹外卖", "BW外卖");
        return content.trim();
    }

    private List<Map<String, Object>> defineUserTools() {
        List<Map<String, Object>> tools = new ArrayList<>();
        
        tools.add(createFunctionTool("get_menu", "获取菜品列表", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("get_dish_detail", "获取菜品详情", 
            mapOf("type", "object", "properties", 
                mapOf("dishId", mapOf("type", "integer", "description", "菜品ID")))));
        
        tools.add(createFunctionTool("get_categories", "获取菜品分类", 
            mapOf("type", "object", "properties", 
                mapOf("type", mapOf("type", "integer", "description", "分类类型，1菜品，2套餐")))));
        
        tools.add(createFunctionTool("get_recommend_dishes", "获取推荐菜品", 
            mapOf("type", "object", "properties", 
                mapOf("limit", mapOf("type", "integer", "description", "推荐数量，默认5")))));
        
        tools.add(createFunctionTool("add_to_cart", "添加到购物车", 
            mapOf("type", "object", "properties", 
                mapOf("dishId", mapOf("type", "integer", "description", "菜品ID"), 
                      "number", mapOf("type", "integer", "description", "数量"), 
                      "dishFlavor", mapOf("type", "string", "description", "口味")))));
        
        tools.add(createFunctionTool("show_cart", "查看购物车", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("submit_order", "提交订单", 
            mapOf("type", "object", "properties", 
                mapOf("addressBookId", mapOf("type", "integer", "description", "地址ID"), 
                      "payMethod", mapOf("type", "integer", "description", "支付方式，1微信，2支付宝")))));
        
        tools.add(createFunctionTool("query_order_detail", "查询订单详情", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID")))));
        
        tools.add(createFunctionTool("query_order_status", "查询订单列表", 
            mapOf("type", "object", "properties", 
                mapOf("status", mapOf("type", "integer", "description", "订单状态，不传则查询全部")))));
        
        tools.add(createFunctionTool("query_history_orders", "查询历史订单", 
            mapOf("type", "object", "properties", 
                mapOf("page", mapOf("type", "integer", "description", "页码"), 
                      "pageSize", mapOf("type", "integer", "description", "每页数量")))));
        
        tools.add(createFunctionTool("cancel_order_user", "取消订单", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID")))));
        
        return tools;
    }

    private List<Map<String, Object>> defineAdminTools() {
        List<Map<String, Object>> tools = new ArrayList<>();
        
        tools.add(createFunctionTool("get_today_business_data", "获取今日营业额、有效订单数等数据", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("get_order_overview", "获取订单概览(待接单、待派送、已完成等)", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("query_order_detail_admin", "查询订单详情", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID")))));
        
        tools.add(createFunctionTool("search_orders", "搜索订单", 
            mapOf("type", "object", "properties", 
                mapOf("keyword", mapOf("type", "string", "description", "关键词(订单号/手机号)"), 
                      "status", mapOf("type", "integer", "description", "订单状态")))));
        
        tools.add(createFunctionTool("confirm_order", "管理员接单", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID")))));
        
        tools.add(createFunctionTool("confirm_all_pending_orders", "一键接单所有处于待接单状态的订单", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("delivery_order", "管理员派送订单", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID")))));
        
        tools.add(createFunctionTool("delivery_all_waiting_orders", "一键派送所有处于待派送状态的订单", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("complete_order", "管理员完成单个订单", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID")))));
        
        tools.add(createFunctionTool("complete_all_delivery_orders", "一键完成所有处于派送中状态的订单", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("cancel_order_admin", "管理员取消订单", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID"), 
                      "cancelReason", mapOf("type", "string", "description", "取消原因")))));
        
        tools.add(createFunctionTool("reject_order_admin", "管理员拒单", 
            mapOf("type", "object", "properties", 
                mapOf("orderId", mapOf("type", "integer", "description", "订单ID"), 
                      "rejectionReason", mapOf("type", "string", "description", "拒单原因")))));
        
        tools.add(createFunctionTool("start_stop_dish", "菜品起售或停售", 
            mapOf("type", "object", "properties", 
                mapOf("dishId", mapOf("type", "integer", "description", "菜品ID"), 
                      "status", mapOf("type", "integer", "description", "1起售，0停售")))));
        
        tools.add(createFunctionTool("get_dish_detail_admin", "获取菜品详情", 
            mapOf("type", "object", "properties", 
                mapOf("dishId", mapOf("type", "integer", "description", "菜品ID")))));
        
        tools.add(createFunctionTool("get_all_categories", "获取所有分类", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("get_dishes_by_category", "按分类查询菜品", 
            mapOf("type", "object", "properties", 
                mapOf("categoryId", mapOf("type", "integer", "description", "分类ID")))));
        
        tools.add(createFunctionTool("set_shop_open", "设置店铺营业或打烊状态",
            mapOf("type", "object", "properties",
                mapOf("status", mapOf("type", "integer", "description", "状态值，1表示营业中，0表示打烊中")))));
        
        tools.add(createFunctionTool("get_shop_open", "获取店铺当前是营业还是打烊状态",
            mapOf("type", "object", "properties", new HashMap<>())));
        
        tools.add(createFunctionTool("get_total_business_data", "获取所有时间的累计营业数据", 
            mapOf("type", "object", "properties", new HashMap<>())));
        
        return tools;
    }

    private String executeFunction(String name, String arguments) {
        log.info("执行工具函数: {}, 参数: {}", name, arguments);
        try {
            JSONObject args = parseArguments(arguments);
            
            switch (name) {
                // 用户端工具
                case "get_menu":
                    return getMenu();
                case "get_dish_detail":
                    return getDishDetail(args.getLong("dishId"));
                case "get_categories":
                    return getCategories(args.getInteger("type"));
                case "get_recommend_dishes":
                    return getRecommendDishes(args.getInteger("limit"));
                case "add_to_cart":
                    shoppingCartService.addShoppingCart(JSON.parseObject(arguments, ShoppingCartDTO.class));
                    return "已成功加入购物车";
                case "show_cart":
                    return JSON.toJSONString(shoppingCartService.showShoppingCart());
                case "submit_order":
                    return JSON.toJSONString(orderService.submitOrder(JSON.parseObject(arguments, OrdersSubmitDTO.class)));
                case "query_order_detail":
                    return getOrderDetail(args.getLong("orderId"));
                case "query_order_status":
                    return getOrdersByStatus(args.getInteger("status"));
                case "query_history_orders":
                    return getHistoryOrders(args.getInteger("page"), args.getInteger("pageSize"));
                case "cancel_order_user":
                    orderService.userCancelById(args.getLong("orderId"));
                    return "订单取消成功";
                
                // 管理端工具
                case "get_today_business_data":
                    return getTodayBusinessData();
                case "get_order_overview":
                    return getOrderOverview();
                case "query_order_detail_admin":
                    return getOrderDetail(args.getLong("orderId"));
                case "search_orders":
                    return searchOrders(args.getString("keyword"), args.getInteger("status"));
                case "confirm_order":
                    return confirmOrder(args.getLong("orderId"));
                case "confirm_all_pending_orders":
                    return confirmAllPendingOrders();
                case "delivery_order":
                    return deliveryOrder(args.getLong("orderId"));
                case "delivery_all_waiting_orders":
                    return deliveryAllWaitingOrders();
                case "complete_order":
                    return completeOrder(args.getLong("orderId"));
                case "complete_all_delivery_orders":
                    return completeAllDeliveryOrders();
                case "cancel_order_admin":
                    return cancelOrderAdmin(args.getLong("orderId"), args.getString("cancelReason"));
                case "reject_order_admin":
                    return rejectOrderAdmin(args.getLong("orderId"), args.getString("rejectionReason"));
                case "start_stop_dish":
                    return startStopDish(args.getLong("dishId"), args.getInteger("status"));
                case "get_dish_detail_admin":
                    return getDishDetail(args.getLong("dishId"));
                case "get_all_categories":
                    return getAllCategories();
                case "get_dishes_by_category":
                    return getDishesByCategory(args.getLong("categoryId"));
                case "set_shop_open":
                    return setShopOpen(args.getInteger("status"));
                case "get_shop_open":
                    return getShopOpen();
                case "get_total_business_data":
                    return getTotalBusinessData();
                
                default:
                    return "未知函数: " + name;
            }
        } catch (IllegalArgumentException e) {
            log.warn("参数校验失败: {}", e.getMessage());
            return "参数错误: " + e.getMessage();
        } catch (Exception e) {
            log.error("工具函数执行异常: {}", name, e);
            return "操作失败: " + e.getMessage();
        }
    }

    private JSONObject parseArguments(String arguments) {
        if (arguments == null || arguments.trim().isEmpty()) {
            return new JSONObject();
        }
        try {
            return JSON.parseObject(arguments);
        } catch (Exception e) {
            log.warn("参数解析失败: {}", arguments);
            throw new IllegalArgumentException("参数格式不正确");
        }
    }

    private String getMenu() {
        String cacheKey = AI_MENU_CACHE_KEY;
        Object cached = redisTemplate.opsForValue().get(cacheKey);
        
        if (cached != null) {
            log.debug("从缓存获取菜品列表");
            return cached.toString();
        }
        
        List<DishVO> menu = dishService.listWithFlavor(new Dish());
        String result = menu == null ? "[]" : JSON.toJSONString(menu);
        
        redisTemplate.opsForValue().set(cacheKey, result, CACHE_EXPIRE_MINUTES, TimeUnit.MINUTES);
        return result;
    }

    private String getDishDetail(Long dishId) {
        if (dishId == null || dishId <= 0) {
            throw new IllegalArgumentException("菜品ID无效");
        }
        DishVO dish = dishService.getByIdWithFlavor(dishId);
        return dish == null ? "{\"error\": \"菜品不存在\"}" : JSON.toJSONString(dish);
    }

    private String getCategories(Integer type) {
        List<Category> categories = categoryService.list(type);
        return categories == null ? "[]" : JSON.toJSONString(categories);
    }

    private String getRecommendDishes(Integer limit) {
        if (limit == null || limit <= 0) {
            limit = 5;
        }
        
        List<DishVO> menu = dishService.listWithFlavor(new Dish());
        if (menu == null || menu.isEmpty()) {
            return "[]";
        }
        
        List<DishVO> recommend = menu.stream()
            .filter(d -> d.getStatus() == 1)
            .limit(limit)
            .collect(Collectors.toList());
        
        return JSON.toJSONString(recommend);
    }

    /**
     * 根据订单号获取订单对象
     * @param orderNumber 订单号（字符串形式，可以是数字或字符串订单号）
     * @return 订单对象，如果未找到返回null
     */
    private Orders getOrderByNumber(String orderNumber) {
        if (orderNumber == null || orderNumber.trim().isEmpty()) {
            return null;
        }
        
        // 先尝试作为订单号查询
        Orders order = orderMapper.getByNumber(orderNumber.trim());
        if (order != null) {
            return order;
        }
        
        // 如果订单号是纯数字，也尝试作为订单ID查询
        try {
            Long orderId = Long.parseLong(orderNumber.trim());
            return orderMapper.getById(orderId);
        } catch (NumberFormatException e) {
            return null;
        }
    }
    
    private String getOrderDetail(Long orderId) {
        if (orderId == null || orderId <= 0) {
            return "订单ID无效，请提供正确的订单号";
        }
        
        // 先检查订单是否存在
        Orders order = orderMapper.getById(orderId);
        if (order == null) {
            return "订单 " + orderId + " 不存在，请确认订单号是否正确";
        }
        
        OrderVO orderVO = orderService.details(orderId);
        if (orderVO == null) {
            return "订单 " + orderId + " 的详情信息获取失败";
        }
        
        return JSON.toJSONString(orderVO);
    }

    private String getOrdersByStatus(Integer status) {
        PageResult result = orderService.pageQuery4User(1, 20, status);
        return JSON.toJSONString(result);
    }

    private String getHistoryOrders(Integer page, Integer pageSize) {
        if (page == null || page <= 0) {
            page = 1;
        }
        if (pageSize == null || pageSize <= 0) {
            pageSize = 10;
        }
        PageResult result = orderService.pageQuery4User(page, pageSize, null);
        return JSON.toJSONString(result);
    }

    private String getTodayBusinessData() {
        LocalDateTime todayBegin = LocalDateTime.now().with(LocalTime.MIN);
        LocalDateTime todayEnd = LocalDateTime.now().with(LocalTime.MAX);
        BusinessDataVO data = workspaceService.getBusinessData(todayBegin, todayEnd);
        return data == null ? "{}" : JSON.toJSONString(data);
    }

    private String getOrderOverview() {
        com.sky.vo.OrderStatisticsVO stats = orderService.statistics();
        Map<String, Object> overview = new HashMap<>();
        overview.put("待接单", stats.getToBeConfirmed());
        overview.put("待派送", stats.getConfirmed());
        overview.put("派送中", stats.getDeliveryInProgress());
        return JSON.toJSONString(overview);
    }

    private String searchOrders(String keyword, Integer status) {
        OrdersPageQueryDTO queryDTO = new OrdersPageQueryDTO();
        if (keyword != null && !keyword.isEmpty()) {
            // 尝试作为订单号或手机号搜索
            queryDTO.setNumber(keyword);
            queryDTO.setPhone(keyword);
        }
        queryDTO.setStatus(status);
        queryDTO.setPage(1);
        queryDTO.setPageSize(20);
        PageResult result = orderService.conditionSearch(queryDTO);
        return JSON.toJSONString(result);
    }

    private String confirmOrder(Long orderId) {
        if (orderId == null || orderId <= 0) {
            return "订单ID无效，请提供正确的订单号";
        }
        
        // 使用订单号查询（支持订单号和订单ID）
        Orders order = getOrderByNumber(orderId.toString());
        if (order == null) {
            return "订单 " + orderId + " 不存在，请确认订单号是否正确";
        }
        
        // 检查订单状态是否为"待接单"（状态码2）
        if (!Orders.TO_BE_CONFIRMED.equals(order.getStatus())) {
            String statusDesc = getOrderStatusDesc(order.getStatus());
            return "订单 " + order.getNumber() + " 当前状态为【" + statusDesc + "】，只有【待接单】状态的订单才能接单";
        }
        
        OrdersConfirmDTO confirmDTO = new OrdersConfirmDTO();
        confirmDTO.setId(order.getId());
        orderService.confirm(confirmDTO);
        return "订单 " + order.getNumber() + " 已成功接单";
    }

    private String confirmAllPendingOrders() {
        OrdersPageQueryDTO queryDTO = new OrdersPageQueryDTO();
        queryDTO.setStatus(2);
        queryDTO.setPage(1);
        queryDTO.setPageSize(100);
        PageResult pr = orderService.conditionSearch(queryDTO);
        List<OrderVO> orders = (List<OrderVO>) pr.getRecords();
        
        if (orders == null || orders.isEmpty()) {
            return "当前没有待接单的订单";
        }
        
        int successCount = 0;
        for (OrderVO vo : orders) {
            try {
                OrdersConfirmDTO dto = new OrdersConfirmDTO();
                dto.setId(vo.getId());
                orderService.confirm(dto);
                successCount++;
            } catch (Exception e) {
                log.error("批量接单跳过订单 {}: {}", vo.getId(), e.getMessage());
            }
        }
        return "成功接单 " + successCount + " 个订单";
    }

    private String deliveryOrder(Long orderId) {
        if (orderId == null || orderId <= 0) {
            return "订单ID无效，请提供正确的订单号";
        }
        
        // 使用订单号查询（支持订单号和订单ID）
        Orders order = getOrderByNumber(orderId.toString());
        if (order == null) {
            return "订单 " + orderId + " 不存在，请确认订单号是否正确";
        }
        
        // 检查订单状态是否为"已接单"（状态码3）
        if (!Orders.CONFIRMED.equals(order.getStatus())) {
            String statusDesc = getOrderStatusDesc(order.getStatus());
            return "订单 " + order.getNumber() + " 当前状态为【" + statusDesc + "】，只有【已接单】状态的订单才能派送";
        }
        
        orderService.delivery(order.getId());
        return "订单 " + order.getNumber() + " 已开始派送";
    }
    
    private String getOrderStatusDesc(Integer status) {
        if (status == null) return "未知";
        switch (status) {
            case 1: return "待付款";
            case 2: return "待接单";
            case 3: return "已接单";
            case 4: return "派送中";
            case 5: return "已完成";
            case 6: return "已取消";
            case 7: return "退款中";
            case 8: return "已退款";
            default: return "未知";
        }
    }

    private String deliveryAllWaitingOrders() {
        OrdersPageQueryDTO queryDTO = new OrdersPageQueryDTO();
        queryDTO.setStatus(3);
        queryDTO.setPage(1);
        queryDTO.setPageSize(100);
        PageResult pr = orderService.conditionSearch(queryDTO);
        List<OrderVO> orders = (List<OrderVO>) pr.getRecords();
        
        if (orders == null || orders.isEmpty()) {
            return "当前没有待派送的订单";
        }
        
        int successCount = 0;
        for (OrderVO vo : orders) {
            try {
                orderService.delivery(vo.getId());
                successCount++;
            } catch (Exception e) {
                log.error("批量派送跳过订单 {}: {}", vo.getId(), e.getMessage());
            }
        }
        return "成功派送 " + successCount + " 个订单";
    }

    private String completeOrder(Long orderId) {
        if (orderId == null || orderId <= 0) {
            return "订单ID无效，请提供正确的订单号";
        }
        
        // 使用订单号查询（支持订单号和订单ID）
        Orders order = getOrderByNumber(orderId.toString());
        if (order == null) {
            return "订单 " + orderId + " 不存在，请确认订单号是否正确";
        }
        
        // 检查订单状态是否为"派送中"（状态码4）
        if (!Orders.DELIVERY_IN_PROGRESS.equals(order.getStatus())) {
            String statusDesc = getOrderStatusDesc(order.getStatus());
            return "订单 " + order.getNumber() + " 当前状态为【" + statusDesc + "】，只有【派送中】状态的订单才能完成";
        }
        
        orderService.complete(order.getId());
        return "订单 " + order.getNumber() + " 已完成";
    }

    private String completeAllDeliveryOrders() {
        OrdersPageQueryDTO queryDTO = new OrdersPageQueryDTO();
        queryDTO.setStatus(4);
        queryDTO.setPage(1);
        queryDTO.setPageSize(100);
        PageResult pr = orderService.conditionSearch(queryDTO);
        List<OrderVO> orders = (List<OrderVO>) pr.getRecords();
        
        if (orders == null || orders.isEmpty()) {
            return "当前没有派送中的订单";
        }
        
        int successCount = 0;
        for (OrderVO vo : orders) {
            try {
                orderService.complete(vo.getId());
                successCount++;
            } catch (Exception e) {
                log.error("批量完成跳过订单 {}: {}", vo.getId(), e.getMessage());
            }
        }
        return "成功完成 " + successCount + " 个订单";
    }

    private String cancelOrderAdmin(Long orderId, String cancelReason) throws Exception {
        if (orderId == null || orderId <= 0) {
            return "订单ID无效，请提供正确的订单号";
        }
        
        // 使用订单号查询（支持订单号和订单ID）
        Orders order = getOrderByNumber(orderId.toString());
        if (order == null) {
            return "订单 " + orderId + " 不存在，请确认订单号是否正确";
        }
        
        // 取消订单可以是多种状态：待接单(2)、已接单(3)、派送中(4)
        // 但已完成(5)、已取消(6)、退款中(7)、已退款(8)不能取消
        if (order.getStatus() == null || 
            order.getStatus() == Orders.COMPLETED || 
            order.getStatus() == Orders.CANCELLED ||
            order.getStatus() == 7 || // 退款中
            order.getStatus() == 8) { // 已退款
            String statusDesc = getOrderStatusDesc(order.getStatus());
            return "订单 " + order.getNumber() + " 当前状态为【" + statusDesc + "】，无法取消";
        }
        
        if (cancelReason == null || cancelReason.trim().isEmpty()) {
            cancelReason = "商家取消";
        }
        OrdersCancelDTO cancelDTO = new OrdersCancelDTO();
        cancelDTO.setId(order.getId());
        cancelDTO.setCancelReason(cancelReason);
        orderService.cancel(cancelDTO);
        return "订单 " + order.getNumber() + " 取消成功";
    }

    private String rejectOrderAdmin(Long orderId, String rejectionReason) throws Exception {
        if (orderId == null || orderId <= 0) {
            return "订单ID无效，请提供正确的订单号";
        }
        
        // 使用订单号查询（支持订单号和订单ID）
        Orders order = getOrderByNumber(orderId.toString());
        if (order == null) {
            return "订单 " + orderId + " 不存在，请确认订单号是否正确";
        }
        
        // 拒单只能对待接单(2)状态的订单进行
        if (!Orders.TO_BE_CONFIRMED.equals(order.getStatus())) {
            String statusDesc = getOrderStatusDesc(order.getStatus());
            return "订单 " + order.getNumber() + " 当前状态为【" + statusDesc + "】，只有【待接单】状态的订单才能拒单";
        }
        
        if (rejectionReason == null || rejectionReason.trim().isEmpty()) {
            rejectionReason = "商家拒单";
        }
        OrdersRejectionDTO rejectionDTO = new OrdersRejectionDTO();
        rejectionDTO.setId(order.getId());
        rejectionDTO.setRejectionReason(rejectionReason);
        orderService.rejection(rejectionDTO);
        return "订单 " + order.getNumber() + " 拒单操作成功";
    }

    private String startStopDish(Long dishId, Integer status) {
        if (dishId == null || dishId <= 0) {
            throw new IllegalArgumentException("菜品ID无效");
        }
        if (status == null || (status != 0 && status != 1)) {
            throw new IllegalArgumentException("状态值必须为0或1");
        }
        dishService.startOrStop(status, dishId);
        return status == 1 ? "菜品已起售" : "菜品已停售";
    }

    private String getAllCategories() {
        String cacheKey = AI_CATEGORY_CACHE_KEY;
        Object cached = redisTemplate.opsForValue().get(cacheKey);
        
        if (cached != null) {
            log.debug("从缓存获取分类列表");
            return cached.toString();
        }
        
        List<Category> categories = categoryService.list(null);
        String result = categories == null ? "[]" : JSON.toJSONString(categories);
        
        redisTemplate.opsForValue().set(cacheKey, result, CACHE_EXPIRE_MINUTES, TimeUnit.MINUTES);
        return result;
    }

    private String getDishesByCategory(Long categoryId) {
        if (categoryId == null || categoryId <= 0) {
            throw new IllegalArgumentException("分类ID无效");
        }
        List<DishVO> dishes = dishService.listWithFlavor(new Dish() {{ setCategoryId(categoryId); }});
        return dishes == null ? "[]" : JSON.toJSONString(dishes);
    }

    private String setShopOpen(Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new IllegalArgumentException("状态值必须为0或1");
        }
        String key = "SHOP_STATUS";
        redisTemplate.opsForValue().set(key, status);
        return status == 1 ? "店铺已设置为营业中" : "店铺已设置为打烊中";
    }

    private String getShopOpen() {
        String key = "SHOP_STATUS";
        Integer status = (Integer) redisTemplate.opsForValue().get(key);
        if (status == null) {
            return "{\"status\": null, \"message\": \"未设置营业状态\"}";
        }
        return "{\"status\": " + status + ", \"message\": \"" + (status == 1 ? "营业中" : "打烊中") + "\"}";
    }
    
    private String getTotalBusinessData() {
        Map<String, Object> data = new HashMap<>();
        
        Map<String, Object> map = new HashMap<>();
        map.put("status", Orders.COMPLETED);
        Double totalTurnover = orderMapper.sumByMap(map);
        totalTurnover = totalTurnover == null ? 0.0 : totalTurnover;
        
        Integer totalOrders = orderMapper.countByMap(map);
        
        Integer totalUsers = userMapper.countByMap(new HashMap<>());
        
        data.put("totalTurnover", totalTurnover);
        data.put("totalOrders", totalOrders);
        data.put("totalUsers", totalUsers);
        
        return JSON.toJSONString(data);
    }

    @Override
    public List<Map<String, Object>> getHistory(String type) {
        Long currentId = getCurrentUserId();
        String redisKey = AI_HISTORY_KEY_PREFIX + type + ":" + currentId;
        
        Object historyObj = redisTemplate.opsForValue().get(redisKey);
        List<Map<String, Object>> history = null;
        
        if (historyObj instanceof String) {
            history = JSON.parseObject((String) historyObj, new com.alibaba.fastjson.TypeReference<List<Map<String, Object>>>(){});
        } else if (historyObj instanceof List) {
            history = (List<Map<String, Object>>) historyObj;
        }
        
        if (history == null) {
            return new ArrayList<>();
        }
        
        return history.stream()
                .filter(m -> {
                    String role = (String) m.get("role");
                    if ("user".equals(role)) {
                        return true;
                    }
                    if ("assistant".equals(role)) {
                        Object content = m.get("content");
                        return content != null && !content.toString().trim().isEmpty();
                    }
                    return false;
                })
                .collect(Collectors.toList());
    }

    @Override
    public void clearHistory(String type) {
        Long currentId = getCurrentUserId();
        String redisKey = AI_HISTORY_KEY_PREFIX + type + ":" + currentId;
        redisTemplate.delete(redisKey);
        log.info("已清除用户 {} 的{}对话历史", currentId, type);
    }

    private JSONObject callLlm(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", aiProperties.getModel());
        body.put("messages", messages);
        body.put("temperature", 0.7);
        body.put("max_tokens", 2048);
        
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }

        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + aiProperties.getApiKey());
        headers.put("Content-Type", "application/json");

        try {
            String responseJson = HttpClientUtil.doPostJson(aiProperties.getApiUrl(), JSON.toJSONString(body), headers);
            log.debug("LLM响应: {}", responseJson);
            return JSON.parseObject(responseJson);
        } catch (Exception e) {
            log.error("调用LLM失败", e);
            return null;
        }
    }

    private Map<String, Object> createMessage(String role, String content) {
        Map<String, Object> msg = new HashMap<>();
        msg.put("role", role);
        msg.put("content", content);
        return msg;
    }

    private Map<String, Object> mapOf(Object... args) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            map.put((String) args[i], args[i + 1]);
        }
        return map;
    }

    private Map<String, Object> createFunctionTool(String name, String description, Map<String, Object> parameters) {
        Map<String, Object> tool = new HashMap<>();
        tool.put("type", "function");
        
        Map<String, Object> function = new HashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);
        
        List<String> required = new ArrayList<>();
        if ("add_to_cart".equals(name)) {
            required.add("dishId");
        } else if ("submit_order".equals(name)) {
            required.add("addressBookId");
            required.add("payMethod");
        } else if ("query_order_detail".equals(name) || "query_order_detail_admin".equals(name)) {
            required.add("orderId");
        } else if ("cancel_order_user".equals(name)) {
            required.add("orderId");
        } else if ("confirm_order".equals(name)) {
            required.add("orderId");
        } else if ("delivery_order".equals(name)) {
            required.add("orderId");
        } else if ("complete_order".equals(name)) {
            required.add("orderId");
        } else if ("cancel_order_admin".equals(name)) {
            required.add("orderId");
        } else if ("reject_order_admin".equals(name)) {
            required.add("orderId");
        } else if ("start_stop_dish".equals(name)) {
            required.add("dishId");
            required.add("status");
        } else if ("get_dish_detail".equals(name) || "get_dish_detail_admin".equals(name)) {
            required.add("dishId");
        } else if ("get_dishes_by_category".equals(name)) {
            required.add("categoryId");
        }
        
        function.put("required", required);
        tool.put("function", function);
        return tool;
    }
}