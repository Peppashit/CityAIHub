package com.hmdp.utils;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.annotation.Resource;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class SlidingWindowLimitAspect {
    @Resource
    private RedissonClient redissonClient;
    private static final Logger log = LoggerFactory.getLogger(SlidingWindowLimitAspect.class);

    private static final String RATE_LIMIT_PREFIX = "rate_limit";

    @Around("@annotation(slidingWindowLimit)")
    public Object around(ProceedingJoinPoint joinPoint, SlidingWindowLimit slidingWindowLimit) throws Throwable {
        //获取方法签名
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        String methodName = method.getName();
        //判断是否为Http请求
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if(attributes == null){
            log.warn("方法 {} 不在 Web 请求上下文中，跳过限流检查。", methodName);
            return joinPoint.proceed();
        }
        try {
            Object parseSpEL = parseSpEL(joinPoint, signature, slidingWindowLimit.keySpEL());
            String rateLimitKey = buildRateLimitKey(parseSpEL, slidingWindowLimit);
            if(isRateLimited(rateLimitKey, slidingWindowLimit.windowSize(), slidingWindowLimit.timeUnit(), slidingWindowLimit.maxRequests())){
                throw new RateLimitExceededException("Rate limit exceeded");
            }
            return joinPoint.proceed();
        }catch (RateLimitExceededException e){
            log.warn("方法 {} 触发了限流，已拒绝访问。", methodName);
            throw e;
        }catch (Exception e){
            log.error("方法 {} 触发了异常，已拒绝访问。", methodName, e);
            throw e;
        }
    }

    private Object parseSpEL(ProceedingJoinPoint joinPoint,MethodSignature signature, String keySpEL){
        StandardEvaluationContext context = new StandardEvaluationContext();

        Object[] args = joinPoint.getArgs();
        String[] parameterNames = signature.getParameterNames();

        for (int i = 0; i < args.length; i++) {
            if(parameterNames!=null && i< parameterNames.length){
                context.setVariable(parameterNames[i], args[i]);
            }else {
                context.setVariable("arg" + i, args[i]);
            }
        }

        ExpressionParser parser = new SpelExpressionParser();
        return parser.parseExpression(keySpEL).getValue(context);
    }

    private String buildRateLimitKey(Object keyValue, SlidingWindowLimit slidingWindowLimit){
        if(keyValue == null){
            throw new IllegalArgumentException("限流参数不能为空");
        }
        
        // 判断是否开启全局限流
        if(slidingWindowLimit.globalLimit()){
            // 全局限流：所有用户共享一个限流桶
            return String.format("%s:global:%s:%s",
                    RATE_LIMIT_PREFIX,
                    slidingWindowLimit.keySpEL(),
                    keyValue);
        } else {
            // 用户级限流：每个用户独立限流
            Long userId = UserHolder.getUser().getId();
            return String.format("%s:%d:%s:%s",
                    RATE_LIMIT_PREFIX,
                    userId,
                    slidingWindowLimit.keySpEL(),
                    keyValue);
        }
    }

    private boolean isRateLimited(String key, int windowSize, TimeUnit timeUnit, int maxRequests) {
        // 1. 计算窗口大小（毫秒）
        long windowMillis = convertToMillis(windowSize, timeUnit);
        // 2. 获取当前时间和窗口起始时间
        long currentTime = System.currentTimeMillis();
        long windowStartTime = currentTime - windowMillis;
        // 3. 生成唯一请求ID
        String requestId = UUID.randomUUID().toString();
        // 4. 计算过期时间（秒）
        long expireSeconds = calculateExpireSeconds(windowMillis);
        // 5. Lua脚本（使用分数范围精确统计）
        String luaScript =
                "redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', ARGV[2])\n" +  // 清理过期数据
                        "local count = redis.call('ZCOUNT', KEYS[1], ARGV[2], ARGV[1])\n" +  // 精确统计窗口内请求
                        "if count >= tonumber(ARGV[4]) then\n" +
                        "    return 1\n" +  // 触发限流
                        "end\n" +
                        "redis.call('ZADD', KEYS[1], ARGV[1], ARGV[3])\n" +  // 添加当前请求
                        "redis.call('EXPIRE', KEYS[1], ARGV[5])\n" +  // 设置过期时间
                        "return 0";  // 允许通过

        try {
            RScript script = redissonClient.getScript();
            Long result = script.eval(
                    RScript.Mode.READ_WRITE,
                    luaScript,
                    RScript.ReturnType.INTEGER,
                    Collections.singletonList(key),
                    currentTime, windowStartTime, requestId, maxRequests, expireSeconds
            );
            return result != null && result == 1;
        } catch (Exception e) {
            log.error("限流服务异常，降级放行", e);
            return false; // Redis故障时允许请求
        }
    }
    private long calculateExpireSeconds(long windowMillis) {
        // 过期时间 = 2 * 窗口大小（秒），向上取整
        double expireSec = (windowMillis * 2.0) / 1000;
        long result = (long) Math.ceil(expireSec);
        return Math.max(1, result); // 至少1秒
    }


    /**
     * 时间单位转换，将时间单位转换为毫秒数
     * @param windowSize 窗口大小
     * @param timeUnit 时间单位
     * @return
     */
    private long convertToMillis(int windowSize, TimeUnit timeUnit){
        return switch (timeUnit){
            case NANOSECONDS, SECONDS, MICROSECONDS, MINUTES, HOURS, DAYS -> timeUnit.toMillis(windowSize);
            case MILLISECONDS -> windowSize;
            default -> throw new IllegalArgumentException("不支持的时间单位: " + timeUnit);
        };
    }
}


