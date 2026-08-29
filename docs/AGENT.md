# AI 探店助手 Agent 设计说明

在**不改动原有代码架构**的前提下，新增了 `com.hmdp.ai` 包，提供两个 AI 能力：

| 功能 | 接口 | 说明 |
|---|---|---|
| AI 探店助手 | `POST /ai/agent/chat` | 多轮对话 Agent，通过 **Function Calling（工具调用）** 查询真实业务数据后作答 |
| 笔记智能摘要 | `GET /ai/blog/summary/{id}` | 把探店长笔记浓缩成一句话卖点，结果缓存 1 小时 |

## 1. Agent 工作原理（ReAct + Function Calling）

```
用户提问 ──► LLM思考 ──► 需要数据？──是──► 返回 tool_calls
                ▲                            │
                │                            ▼
                │                    执行对应工具（查MySQL/Redis）
                │                            │
                └── 否，输出最终答案 ◄── 把观测结果作为tool消息回传
```

- **工具注册**：`AgentTool` 接口统一描述（name/description/parameters JSON Schema/execute），
  `HmdpTools` 把已有 Service 封装成 5 个工具：
  - `listShopTypes` 类别词→typeId 映射
  - `searchShops` 关键字/类型/人均价格组合搜索（按销量排序）
  - `nearbyShops` Redis GEO 按经纬度找附近商铺
  - `shopVouchers` 查店铺优惠券
  - `shopBlogs` 查店铺达人探店笔记
- **执行循环**：`AgentService.chat()` 中最多循环 `ai.max-iterations`(默认6) 轮，防止死循环；
  工具异常统一兜底成文本回传，不会中断对话。
- **会话记忆**：消息历史按 `sessionId` 存 Redis（`ai:agent:session:{id}`，TTL 30 分钟），
  保留 system 提示词 + 最近 `memory-size`(默认16) 条消息，控制上下文长度。
- **防幻觉**：system 提示词强制要求"必须调用工具获取真实数据，禁止编造店名/价格/评分"。

## 2. 接入真实大模型

`application.yml` 的 `ai` 配置兼容任何 **OpenAI 协议**服务，例如智谱 GLM：

```yaml
ai:
  base-url: https://open.bigmodel.cn/api/paas/v4
  api-key: 你的key
  model: glm-4-flash
```

也可通过启动参数覆盖：`--ai.base-url=... --ai.api-key=... --ai.model=...`

## 3. 快速体验

```bash
# 1.登录拿token（验证码在redis login:code:{phone}）
curl -X POST "http://127.0.0.1:8081/user/code?phone=13800000001"
TOKEN=...

# 2.和AI助手对话
curl -X POST http://127.0.0.1:8081/ai/agent/chat \
  -H "authorization: $TOKEN" -H "Content-Type: application/json" \
  -d '{"sessionId":"s1","message":"推荐一家人均100以内、销量高的美食店"}'
# 返回: {"reply":"...","toolTrace":["searchShops → [{id:1,name:105茶餐厅,...}]"]}

# 3.生成笔记摘要
curl http://127.0.0.1:8081/ai/blog/summary/4 -H "authorization: $TOKEN"
```

返回中的 `toolTrace` 记录了 Agent 实际调用了哪些工具，便于观测与调试。

## 4. 面试可讲的点

1. **为什么用 Function Calling 而不是让模型直接回答？**
   模型的知识是静态的，店铺/价格/库存必须查库。工具调用让 LLM 负责"思考决策"，
   业务代码负责"数据获取"，各司其职，且数据永远来自真实数据库，杜绝幻觉。
2. **ReAct 循环的退出条件？** 模型返回的 message 不带 `tool_calls` 即认为思考结束；
   同时设置最大轮数上限兜底，避免无限循环烧 token。
3. **会话记忆为什么放 Redis？** 与项目整体架构一致（无状态服务+Redis集中存储），
   支持多实例水平扩展，TTL 控制冷会话自动清理，裁剪窗口控制 token 成本。
4. **摘要为什么要缓存？** 笔记内容基本不变，摘要属于"读多写少"的派生数据，
   与项目中商铺缓存思路一致：用空间换时间，保护下游（大模型API既慢又贵）。
