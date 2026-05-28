package com.hmdp;

import com.hmdp.service.impl.ShopServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import javax.annotation.Resource;

@SpringBootTest // 启动Spring环境
public class ShopSaveTest {

    @Resource // 注入你的服务
    private ShopServiceImpl shopService;

    @Test
    public void testSaveShopTest() { // 方法必须带()
        // 把 1号店铺 存入Redis，逻辑过期时间 10秒
        shopService.saveShop2Redis(1L, 10L);
        System.out.println("执行成功！");
    }
}