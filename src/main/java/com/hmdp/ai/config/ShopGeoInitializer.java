package com.hmdp.ai.config;

import com.hmdp.entity.Shop;
import com.hmdp.service.IShopService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.hmdp.utils.RedisConstants.SHOP_GEO_KEY;

/**
 * AI工具nearbyShops依赖Redis中的shop:geo:{typeId}索引。
 * 原项目从未写入过该索引，因此这里在启动完成后按tb_shop的经纬度重建，
 * 保证Agent的"附近商铺"能力可用。新增文件，不改动原有业务代码。
 */
@Slf4j
@Component
public class ShopGeoInitializer {

    @Resource
    private IShopService shopService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void rebuildGeoIndex() {
        try {
            List<Shop> shops = shopService.query().isNotNull("x").isNotNull("y").list();
            if (shops.isEmpty()) {
                log.warn("AI-GEO初始化：tb_shop没有带经纬度的商铺，跳过");
                return;
            }
            Map<Long, List<Shop>> byType = shops.stream()
                    .filter(s -> s.getTypeId() != null)
                    .collect(Collectors.groupingBy(Shop::getTypeId));
            int total = 0;
            for (Map.Entry<Long, List<Shop>> entry : byType.entrySet()) {
                String key = SHOP_GEO_KEY + entry.getKey();
                // 先清空，避免已删除的商铺残留在索引里
                stringRedisTemplate.delete(key);
                for (Shop shop : entry.getValue()) {
                    stringRedisTemplate.opsForGeo()
                            .add(key, new Point(shop.getX(), shop.getY()), String.valueOf(shop.getId()));
                }
                total += entry.getValue().size();
                log.info("AI-GEO初始化：{} 写入{}个商铺", key, entry.getValue().size());
            }
            log.info("AI-GEO初始化完成，共{}个商铺、{}个类型", total, byType.size());
        } catch (Exception e) {
            // 初始化失败不能影响应用启动
            log.error("AI-GEO初始化失败，nearbyShops工具将查不到数据", e);
        }
    }
}
