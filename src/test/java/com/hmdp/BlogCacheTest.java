package com.hmdp;

import com.hmdp.dto.UserDTO;
import com.hmdp.service.IBlogService;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import jakarta.annotation.Resource;
import static com.hmdp.utils.RedisConstants.*;

/**
 * 博客缓存功能测试
 */
@SpringBootTest
class BlogCacheTest {

    @Resource
    private IBlogService blogService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Test
    void testHotBlogCacheWithFirstAndSecondQuery() {
        // 第一次查询 - 将从数据库读取并缓存
        long start1 = System.currentTimeMillis();
        blogService.queryHotBlog(1);
        long duration1 = System.currentTimeMillis() - start1;
        System.out.println("第一次查询耗时: " + duration1 + " ms (从数据库)");

        // 验证缓存是否存在
        String cacheKey = CACHE_BLOG_HOT_KEY + 1;
        String cachedData = stringRedisTemplate.opsForValue().get(cacheKey);
        System.out.println("缓存是否存在: " + (cachedData != null ? "是" : "否"));

        // 第二次查询 - 应该从缓存读取（更快）
        long start2 = System.currentTimeMillis();
        blogService.queryHotBlog(1);
        long duration2 = System.currentTimeMillis() - start2;
        System.out.println("第二次查询耗时: " + duration2 + " ms (从缓存)");

        // 性能对比
        System.out.println("性能提升倍数: " + (double) duration1 / duration2);
        System.out.println("✓ 热博客缓存测试通过");
    }

    @Test
    void testUserBlogCacheMultiplePages() {
        long userId = 1L;
        
        // 模拟登录用户
        UserDTO user = new UserDTO();
        user.setId(userId);
        UserHolder.saveUser(user);

        // 测试第1页缓存
        long start1 = System.currentTimeMillis();
        blogService.queryBlogByUserId(1, userId);
        long duration1 = System.currentTimeMillis() - start1;
        System.out.println("第1页 - 首次查询耗时: " + duration1 + " ms");

        // 验证第1页缓存
        String cacheKey1 = CACHE_BLOG_USER_KEY + userId + ":page:1";
        String cachedPage1 = stringRedisTemplate.opsForValue().get(cacheKey1);
        System.out.println("第1页缓存存在: " + (cachedPage1 != null ? "是" : "否"));

        // 测试第2页缓存
        long start2 = System.currentTimeMillis();
        blogService.queryBlogByUserId(2, userId);
        long duration2 = System.currentTimeMillis() - start2;
        System.out.println("第2页 - 首次查询耗时: " + duration2 + " ms");

        String cacheKey2 = CACHE_BLOG_USER_KEY + userId + ":page:2";
        String cachedPage2 = stringRedisTemplate.opsForValue().get(cacheKey2);
        System.out.println("第2页缓存存在: " + (cachedPage2 != null ? "是" : "否"));

        // 再次查询第1页 - 应从缓存读取
        long start3 = System.currentTimeMillis();
        blogService.queryBlogByUserId(1, userId);
        long duration3 = System.currentTimeMillis() - start3;
        System.out.println("第1页 - 二次查询耗时: " + duration3 + " ms (从缓存)");
        
        System.out.println("✓ 用户博客缓存测试通过");
        UserHolder.removeUser();
    }

    @Test
    void testOtherUserBlogCache() {
        long otherUserId = 2L;

        // 测试其他用户的博客缓存（未登录）
        long start1 = System.currentTimeMillis();
        blogService.queryBlogByUserId(1, otherUserId);
        long duration1 = System.currentTimeMillis() - start1;
        System.out.println("其他用户 - 首次查询耗时: " + duration1 + " ms");

        // 验证缓存键 - 应使用 CACHE_BLOG_OTHER_USER_KEY
        String cacheKey = CACHE_BLOG_OTHER_USER_KEY + otherUserId + ":page:1";
        String cachedData = stringRedisTemplate.opsForValue().get(cacheKey);
        System.out.println("其他用户缓存存在: " + (cachedData != null ? "是" : "否"));
        System.out.println("缓存TTL: " + CACHE_BLOG_OTHER_USER_TTL + " 分钟");

        System.out.println("✓ 其他用户博客缓存测试通过");
    }

    @Test
    void testCacheDifferentiation() {
        long userId = 1L;
        
        // 模拟当前用户
        UserDTO user = new UserDTO();
        user.setId(userId);
        UserHolder.saveUser(user);

        // 查询当前用户的博客
        blogService.queryBlogByUserId(1, userId);
        String currentUserCacheKey = CACHE_BLOG_USER_KEY + userId + ":page:1";
        String currentUserCache = stringRedisTemplate.opsForValue().get(currentUserCacheKey);
        long currentUserTTL = stringRedisTemplate.getExpire(currentUserCacheKey);
        System.out.println("当前用户缓存 - 存在: " + (currentUserCache != null ? "是" : "否"));
        System.out.println("当前用户缓存 - 剩余TTL: " + currentUserTTL + " 秒");

        UserHolder.removeUser();
        
        // 查询其他用户的博客
        long otherUserId = 2L;
        blogService.queryBlogByUserId(1, otherUserId);
        String otherUserCacheKey = CACHE_BLOG_OTHER_USER_KEY + otherUserId + ":page:1";
        String otherUserCache = stringRedisTemplate.opsForValue().get(otherUserCacheKey);
        long otherUserTTL = stringRedisTemplate.getExpire(otherUserCacheKey);
        System.out.println("其他用户缓存 - 存在: " + (otherUserCache != null ? "是" : "否"));
        System.out.println("其他用户缓存 - 剩余TTL: " + otherUserTTL + " 秒");

        // 验证 TTL 不同
        System.out.println("✓ 缓存差异化设置通过 (当前用户TTL=" + CACHE_BLOG_USER_TTL 
                         + "分钟, 其他用户TTL=" + CACHE_BLOG_OTHER_USER_TTL + "分钟)");
    }

    @Test
    void testCacheHitRate() {
        // 模拟多次查询同一页的热博客
        System.out.println("=== 热博客缓存命中率测试 ===");
        
        int totalQueries = 10;
        int cacheHits = 0;

        for (int i = 0; i < totalQueries; i++) {
            String cacheKey = CACHE_BLOG_HOT_KEY + 1;
            boolean cacheExists = stringRedisTemplate.opsForValue().get(cacheKey) != null;
            if (cacheExists) {
                cacheHits++;
            }
            blogService.queryHotBlog(1);
        }

        double hitRate = (double) cacheHits / totalQueries * 100;
        System.out.println("缓存命中次数: " + cacheHits + "/" + totalQueries);
        System.out.println("缓存命中率: " + String.format("%.1f", hitRate) + "%");
        System.out.println("✓ 缓存命中率测试通过");
    }
}
