package com.hmdp.ai.tools;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Shop;
import com.hmdp.entity.ShopType;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Voucher;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IShopTypeService;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherService;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.hmdp.utils.RedisConstants.SHOP_GEO_KEY;

/**
 * 黑马点评业务工具集：把已有的Service能力封装成大模型可调用的function
 * 大模型通过调用这些工具获取真实业务数据，避免幻觉
 */
@Component
public class HmdpTools {

    @Resource
    private IShopService shopService;

    @Resource
    private IShopTypeService shopTypeService;

    @Resource
    private IVoucherService voucherService;

    @Resource
    private ISeckillVoucherService seckillVoucherService;

    @Resource
    private IBlogService blogService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    // ---------------- 工具1：查询所有商铺类型 ----------------
    public AgentTool listShopTypes() {
        return new AgentTool() {
            public String name() { return "listShopTypes"; }
            public String description() { return "查询所有商铺类型列表(id和名称)。当用户提到'美食/火锅/KTV'等类别词时，先调用本工具把类别映射为typeId，再用于搜索商铺或找附近商铺"; }
            public Map<String, Object> parameters() { return schema(new HashMap<String, Object>()); }
            public String execute(Map<String, Object> args) {
                List<ShopType> types = shopTypeService.query().orderByAsc("sort").list();
                StringBuilder sb = new StringBuilder("[");
                for (ShopType t : types) {
                    sb.append("{id:").append(t.getId()).append(",name:'").append(t.getName()).append("'},");
                }
                return sb.append("]").toString();
            }
        };
    }

    // ---------------- 工具2：按条件搜索商铺 ----------------
    public AgentTool searchShops() {
        return new AgentTool() {
            public String name() { return "searchShops"; }
            public String description() { return "按条件搜索商铺，返回最多5家(按销量降序)。参数可任意组合：keyword店铺名关键字、typeId商铺类型id、maxPrice人均价格上限(元)，没有价格上限时请省略maxPrice，不要传0"; }
            public Map<String, Object> parameters() {
                Map<String, Object> props = new HashMap<>();
                props.put("keyword", prop("string", "店铺名关键字，可为空"));
                props.put("typeId", prop("integer", "商铺类型id，可先调用listShopTypes获得，可为空"));
                props.put("maxPrice", prop("integer", "人均价格上限，单位元；没有上限时省略，不要传0"));
                return schema(props);
            }
            public String execute(Map<String, Object> args) {
                String keyword = str(args.get("keyword"));
                Long typeId = lng(args.get("typeId"));
                Long maxPrice = lng(args.get("maxPrice"));
                List<Shop> shops = shopService.query()
                        .like(StrUtil.isNotBlank(keyword), "name", keyword)
                        .eq(typeId != null, "type_id", typeId)
                        .le(maxPrice != null, "avg_price", maxPrice)
                        .orderByDesc("sold")
                        .page(new Page<>(1, 5)).getRecords();
                if (shops.isEmpty()) {
                    return "没有符合条件的商铺";
                }
                return shopList(shops);
            }
        };
    }

    // ---------------- 工具3：附近商铺(GEO) ----------------
    public AgentTool nearbyShops() {
        return new AgentTool() {
            public String name() { return "nearbyShops"; }
            public String description() { return "基于Redis GEO查询某类型商铺中距离指定经纬度最近的商铺。typeId必填；x为经度、y为纬度(如北京天安门x=116.397,y=39.909)；distanceKm搜索半径默认5公里"; }
            public Map<String, Object> parameters() {
                Map<String, Object> props = new HashMap<>();
                props.put("typeId", prop("integer", "商铺类型id，必填"));
                props.put("x", prop("number", "经度，必填"));
                props.put("y", prop("number", "纬度，必填"));
                props.put("distanceKm", prop("number", "搜索半径公里数，默认5"));
                return schema(props, "typeId", "x", "y");
            }
            public String execute(Map<String, Object> args) {
                Long typeId = lng(args.get("typeId"));
                Double x = dbl(args.get("x"));
                Double y = dbl(args.get("y"));
                Double distKm = dbl(args.get("distanceKm"));
                if (distKm == null || distKm <= 0) {
                    distKm = 5.0;
                }
                Distance distance = new Distance(distKm, Metrics.KILOMETERS);
                Circle circle = new Circle(new org.springframework.data.geo.Point(x, y), distance);
                GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo()
                        .radius(SHOP_GEO_KEY + typeId, circle);
                if (results == null || results.getContent().isEmpty()) {
                    return "该位置" + distKm + "公里内没有此类商铺";
                }
                StringBuilder sb = new StringBuilder("[").append("数量:").append(results.getContent().size()).append(", ");
                List<Long> ids = new ArrayList<>();
                for (GeoResult<RedisGeoCommands.GeoLocation<String>> r : results.getContent()) {
                    ids.add(Long.valueOf(r.getContent().getName()));
                }
                List<Shop> shops = shopService.listByIds(ids);
                Map<Long, Shop> shopMap = new HashMap<>();
                for (Shop s : shops) {
                    shopMap.put(s.getId(), s);
                }
                for (GeoResult<RedisGeoCommands.GeoLocation<String>> r : results.getContent()) {
                    Shop s = shopMap.get(Long.valueOf(r.getContent().getName()));
                    if (s == null) continue;
                    sb.append("{id:").append(s.getId())
                      .append(",name:'").append(s.getName())
                      .append("',address:'").append(s.getAddress())
                      .append("',distance:").append(String.format("%.2f", r.getDistance().getValue()))
                      .append("km},");
                }
                return sb.append("]").toString();
            }
        };
    }

    // ---------------- 工具4：查询店铺优惠券 ----------------
    public AgentTool shopVouchers() {
        return new AgentTool() {
            public String name() { return "shopVouchers"; }
            public String description() { return "查询某店铺可用的代金券/秒杀券列表，shopId必填"; }
            public Map<String, Object> parameters() {
                Map<String, Object> props = new HashMap<>();
                props.put("shopId", prop("integer", "店铺id，必填"));
                return schema(props, "shopId");
            }
            public String execute(Map<String, Object> args) {
                Long shopId = lng(args.get("shopId"));
                List<Voucher> vouchers = voucherService.query().eq("shop_id", shopId).list();
                if (vouchers.isEmpty()) {
                    return "该店铺暂无优惠券";
                }
                // Voucher.stock是@TableField(exist=false)，秒杀券真实库存在tb_seckill_voucher
                Map<Long, Integer> stockMap = new HashMap<>();
                List<Long> voucherIds = new ArrayList<>();
                for (Voucher v : vouchers) {
                    voucherIds.add(v.getId());
                }
                for (SeckillVoucher sv : seckillVoucherService.listByIds(voucherIds)) {
                    stockMap.put(sv.getVoucherId(), sv.getStock());
                }
                StringBuilder sb = new StringBuilder("[");
                for (Voucher v : vouchers) {
                    String stockStr = v.getType() != null && v.getType() == 1
                            ? String.valueOf(stockMap.getOrDefault(v.getId(), 0))
                            : "不限库存";
                    sb.append("{id:").append(v.getId())
                      .append(",title:'").append(v.getTitle())
                      .append("',pay:").append(v.getPayValue() == null ? 0 : v.getPayValue() / 100.0)
                      .append("元,value:").append(v.getActualValue() == null ? 0 : v.getActualValue() / 100.0)
                      .append("元,type:").append(v.getType() == 1 ? "秒杀券" : "普通券")
                      .append(",stock:").append(stockStr).append("},");
                }
                return sb.append("]").toString();
            }
        };
    }

    // ---------------- 工具5：查询店铺探店笔记 ----------------
    public AgentTool shopBlogs() {
        return new AgentTool() {
            public String name() { return "shopBlogs"; }
            public String description() { return "查询某店铺最近的达人探店笔记(最多3篇)，用于了解真实用户评价，shopId必填"; }
            public Map<String, Object> parameters() {
                Map<String, Object> props = new HashMap<>();
                props.put("shopId", prop("integer", "店铺id，必填"));
                return schema(props, "shopId");
            }
            public String execute(Map<String, Object> args) {
                Long shopId = lng(args.get("shopId"));
                List<Blog> blogs = blogService.query()
                        .eq("shop_id", shopId).orderByDesc("liked")
                        .page(new Page<>(1, 3)).getRecords();
                if (blogs.isEmpty()) {
                    return "该店铺暂无探店笔记";
                }
                StringBuilder sb = new StringBuilder("[");
                for (Blog b : blogs) {
                    sb.append("{title:'").append(b.getTitle())
                      .append("',liked:").append(b.getLiked())
                      .append(",content:'").append(StrUtil.brief(b.getContent(), 80)).append("'},");
                }
                return sb.append("]").toString();
            }
        };
    }

    public List<AgentTool> all() {
        return Arrays.asList(listShopTypes(), searchShops(), nearbyShops(), shopVouchers(), shopBlogs());
    }

    // ---------------- 帮助方法 ----------------

    private String shopList(List<Shop> shops) {
        StringBuilder sb = new StringBuilder("[");
        for (Shop s : shops) {
            sb.append("{id:").append(s.getId())
              .append(",name:'").append(s.getName())
              .append("',area:'").append(s.getArea())
              .append("',address:'").append(s.getAddress())
              .append("',avgPrice:").append(s.getAvgPrice())
              .append("元,sold:").append(s.getSold())
              .append(",score:").append(s.getScore() == null ? 0 : s.getScore() / 10.0).append("},");
        }
        return sb.append("]").toString();
    }

    private Map<String, Object> schema(Map<String, Object> properties, String... required) {
        Map<String, Object> m = new HashMap<>();
        m.put("type", "object");
        m.put("properties", properties);
        if (required.length > 0) {
            m.put("required", Arrays.asList(required));
        }
        return m;
    }

    private Map<String, Object> prop(String type, String desc) {
        Map<String, Object> p = new HashMap<>();
        p.put("type", type);
        p.put("description", desc);
        return p;
    }

    private String str(Object o) {
        return o == null ? null : o.toString();
    }

    private Long lng(Object o) {
        try {
            if (o == null) return null;
            long value = Long.valueOf(o.toString().split("\\.")[0].replaceAll("[^0-9-]", ""));
            return value > 0 ? value : null;
        } catch (Exception e) {
            return null;
        }
    }

    private Double dbl(Object o) {
        try {
            return o == null ? null : Double.valueOf(o.toString().replaceAll("[^0-9.eE-]", ""));
        } catch (Exception e) {
            return null;
        }
    }
}
