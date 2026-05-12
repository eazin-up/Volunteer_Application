# LangChain4j AI志愿填报顾问项目详细分析

## 一、项目概述

这是一个基于 **LangChain4j** 框架的 Java 版本的 AI 智能应用，目标是构建一个"AI志愿填报顾问"系统。项目将大模型（阿里云百炼-通义千问）与传统 Java Web 应用结合，展示了如何在 Java 生态中集成 AI 能力。

### 项目架构图
```
用户 ↔ 前端(HTML) ↔ ChatController ↔ ConsultantService(AI服务) ↔ 大模型(通义千问)
                                         ↓
                                    Redis(会话记忆)
                                    MySQL(预约数据)
                                    RediSearch(向量库)
```

---

## 二、技术栈分析

### 2.1 核心依赖版本
```xml
Spring Boot: 3.5.0
Java: 21
LangChain4j: 1.0.1-beta6
```

### 2.2 主要依赖功能说明

| 依赖 | 版本 | 功能 |
|-----|------|------|
| `langchain4j-open-ai-spring-boot-starter` | 1.0.1-beta6 | 与大模型通信的核心库 |
| `langchain4j-spring-boot-starter` | 1.0.1-beta6 | AiServices 工具类支持 |
| `spring-boot-starter-webflux` | - | 反应式编程，支持流式调用 |
| `langchain4j-reactor` | 1.0.1-beta6 | 集成 Reactor，支持 Flux 流 |
| `spring-boot-starter-data-redis` | - | Redis 集成，用于会话记忆持久化 |
| `langchain4j-easy-rag` | 1.0.1-beta6 | RAG 知识库易用版本 |
| `langchain4j-document-parser-apache-pdfbox` | 1.0.1-beta6 | PDF 文档解析 |
| `langchain4j-community-redis-spring-boot-starter` | 1.0.1-beta6 | Redis 向量数据库支持 |
| `mybatis-spring-boot-starter` | 3.0.3 | 数据库操作 |
| `mysql-connector-j` | - | MySQL 驱动 |

---

## 三、配置文件详解

### 3.1 application.yml 配置

```yaml
langchain4j:
  open-ai:
    # 1. 文本对话模型配置（阻塞式）
    chat-model:
      base-url: https://dashscope.aliyuncs.com/compatible-mode/v1
      api-key: ${API-KEY}  # 环境变量注入
      model-name: qwen-plus
      log-requests: true
      log-responses: true
    
    # 2. 流式对话模型配置
    streaming-chat-model:
      base-url: https://dashscope.aliyuncs.com/compatible-mode/v1
      api-key: ${API-KEY}
      model-name: qwen-plus
      log-requests: true
      log-responses: true
    
    # 3. 向量化模型配置（用于 RAG）
    embedding-model:
      base-url: https://dashscope.aliyuncs.com/compatible-mode/v1
      api-key: ${API-KEY}
      model-name: text-embedding-v3
      log-requests: true
      log-responses: true
      max-segments-per-batch: 10
  
  # 4. Redis 向量数据库配置
  community:
    redis:
      host: localhost
      port: 6379

# Redis 配置（用于会话记忆）
spring:
  data:
    redis:
      host: localhost
      port: 6379
  
  # MySQL 数据库配置
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    url: jdbc:mysql://localhost:3307/volunteer?...&characterEncoding=utf8
    username: root
    password: 1234

# MyBatis 配置
mybatis:
  configuration:
    map-underscore-to-camel-case: true  # 自动转换下划线为驼峰

# 日志级别
logging:
  level:
    dev.langchain4j: debug
```

**关键点**：
- 三个不同的模型配置分别用于不同场景
- API-KEY 通过环境变量注入，提高安全性
- 支持日志输出便于调试

---

## 四、核心类详解

### 4.1 ConsultantService（AI 服务接口）

```java
@AiService(
    wiringMode = AiServiceWiringMode.EXPLICIT,      // 手动装配模式
    chatModel = "openAiChatModel",                   // 普通对话模型
    streamingChatModel = "openAiStreamingChatModel", // 流式对话模型
    chatMemoryProvider = "chatMemoryProvider",       // 会话记忆提供者
    contentRetriever = "contentRetriever",           // RAG 知识库检索器
    tools = "reservationTool"                        // Tools 工具
)
public interface ConsultantService {
    @SystemMessage(fromResource = "system.txt")  // 系统消息从文件加载
    public Flux<String> chat(
        @MemoryId String memoryId,               // 会话 ID（用于隔离不同用户）
        @UserMessage String message              // 用户消息
    );
}
```

**工作流程**：
1. 接收用户消息和会话ID
2. 从 chatMemoryProvider 获取该会话的记忆对象
3. 从 contentRetriever 检索相关知识库内容（RAG）
4. 告知大模型可调用的 tools（预约功能）
5. 调用 streamingChatModel 进行流式对话
6. 将结果以 Flux 流形式返回

### 4.2 ChatController（控制器）

```java
@RestController
public class ChatControllar {
    @Autowired
    private ConsultantService consultantService;

    @RequestMapping(value = "/chat", produces = "text/html;charset=utf-8")
    public Flux<String> chat(String memoryId, String message) {
        return consultantService.chat(memoryId, message);
    }
}
```

**特点**：
- 使用 `Flux<String>` 实现流式响应
- `produces = "text/html;charset=utf-8"` 解决前端乱码问题
- memoryId 用于为不同用户隔离会话记忆

### 4.3 CommonConfig（配置类）

主要功能：

#### a. 会话记忆配置
```java
// 会话记忆提供者 - 为每个用户创建独立的记忆对象
@Bean
public ChatMemoryProvider chatMemoryProvider() {
    return new ChatMemoryProvider() {
        @Override
        public ChatMemory get(Object memoryId) {
            return MessageWindowChatMemory.builder()
                    .id(memoryId)                              // 唯一标识
                    .maxMessages(20)                           // 最大记忆数
                    .chatMemoryStore(redisChatMemoryStore)     // 持久化到 Redis
                    .build();
        }
    };
}
```

**会话记忆原理**：
- 第一个用户 memoryId=1，创建记忆对象A
- 第二个用户 memoryId=2，创建记忆对象B
- 系统维护一个容器，存储 {1→对象A, 2→对象B}
- 用户发送消息时，LangChain4j 自动查找对应的记忆对象
- 用户多次对话时，自动使用之前的记忆，实现上下文连贯

#### b. RAG 知识库配置
```java
// 构建向量数据库（存储）
public EmbeddingStore store() {
    // 1. 加载 PDF 文档
    List<Document> documents = ClassPathDocumentLoader.loadDocuments(
        "content", 
        new ApachePdfBoxDocumentParser()  // PDF 解析器
    );
    
    // 2. 配置文档分割器
    DocumentSplitter ds = DocumentSplitters.recursive(
        500,    // 每个片段最大 500 字符
        100     // 片段间重叠 100 字符（保证语义连贯性）
    );
    
    // 3. 使用 EmbeddingStoreIngestor 完成：分割→向量化→存储
    EmbeddingStoreIngestor ingestor = EmbeddingStoreIngestor.builder()
            .embeddingStore(redisEmbeddingStore)      // Redis 向量数据库
            .documentSplitter(ds)
            .embeddingModel(embeddingModel)            // text-embedding-v3
            .build();
    
    ingestor.ingest(documents);  // 执行向量化
    return redisEmbeddingStore;
}

// 构建向量数据库（检索）
@Bean
public ContentRetriever contentRetriever() {
    return EmbeddingStoreContentRetriever.builder()
            .embeddingStore(redisEmbeddingStore)
            .minScore(0.5)              // 最小余弦相似度置信度（0~1）
            .maxResults(3)              // 最多返回 3 条相关文档
            .embeddingModel(embeddingModel)
            .build();
}
```

**RAG 流程**：
1. **存储阶段**：
   - 加载高校录取分数 PDF 文档
   - 分割为多个文本片段
   - 使用向量模型将每个片段转为向量（数字坐标）
   - 存储到 RediSearch 向量数据库

2. **检索阶段**：
   - 用户问题："西北大学2024年录取分数？"
   - 将问题向量化
   - 计算与库中所有向量的余弦相似度
   - 返回相似度>0.5 的前3条文档片段
   - 将问题 + 检索结果一起发送给大模型
   - 大模型基于最新数据生成答案

### 4.4 ReservationTool（Tools 工具类）

```java
@Component
public class ReservationTool {
    @Autowired
    private ReservationService reservationService;

    // 工具方法 1：预约志愿填报服务
    @Tool("预约志愿填报服务")  // LangChain4j 会自动识别这个方法
    public void addReservation(
            @P("考生姓名") String name,
            @P("考生性别") String gender,
            @P("考生手机号") String phone,
            @P("预约沟通时间，格式为：yyyy-MM-dd'T'HH:mm") String communicationTime,
            @P("考生所在省份") String province,
            @P("考生的预估分数") Integer estimatedScore
    ) {
        Reservation reservation = new Reservation(
            null, name, gender, phone,
            LocalDateTime.parse(communicationTime),
            province, estimatedScore
        );
        reservationService.insert(reservation);
    }

    // 工具方法 2：查询预约信息
    @Tool("根据考生手机号，查询预约单")
    public Reservation findReservation(@P("考生手机号") String phone) {
        return reservationService.findByPhone(phone);
    }
}
```

**Tools 工作流程**：
1. LangChain4j 扫描 @Tool 注解
2. 将方法信息发送给大模型：
   ```
   {
     "type": "function",
     "function": {
       "name": "addReservation",
       "description": "预约志愿填报服务",
       "parameters": {
         "type": "object",
         "properties": {
           "name": {"type": "string", "description": "考生姓名"},
           ...
         }
       }
     }
   }
   ```
3. 大模型识别用户需要调用哪个函数
4. LangChain4j 自动调用对应的 Java 方法
5. 将结果返回给用户

---

## 五、业务流程详解

### 5.1 用户对话流程

```
用户输入消息 → ChatController.chat(memoryId, message)
       ↓
ConsultantService.chat(memoryId, message)
       ↓
LangChain4j 内部：
  1. 从容器中查找 memoryId 对应的 ChatMemory
  2. 如果不存在，调用 chatMemoryProvider.get(memoryId) 创建
  3. 获取之前的对话记录（从 Redis）
  4. 检索 RAG 知识库中相关内容
  5. 告诉大模型可用的 tools（预约功能）
  6. 组织消息发送给大模型：
     系统消息 + 历史对话 + 检索内容 + 当前用户消息
  7. 大模型流式返回响应，逐字推送给前端
  8. 自动保存 Q&A 到 Redis
       ↓
前端实时接收流式数据，逐字显示
```

### 5.2 预约功能触发流程

```
用户："我想预约志愿填报服务"
       ↓
大模型识别需要调用 addReservation 工具
       ↓
返回函数调用请求：
{
  "type": "tool_calls",
  "function": "addReservation",
  "parameters": {
    "name": "小王",
    "gender": "男",
    "phone": "13800000001",
    ...
  }
}
       ↓
LangChain4j 自动调用 ReservationTool.addReservation(...)
       ↓
数据插入 MySQL volunteer.reservation 表
       ↓
返回结果给大模型：预约成功
       ↓
大模型生成友好文案返回用户
```

### 5.3 知识库查询流程

```
用户："西北大学2024年录取分数？"
       ↓
问题向量化：[0.12, 0.45, 0.78, ...]（向量模型处理）
       ↓
在 RediSearch 中计算余弦相似度
       ↓
找到相关文档片段（前3条，相似度 > 0.5）
例如：
  "西北大学2024年在上海录取分数线：598分"
  "西北大学2024年在山东录取分数线：620分"
  ...
       ↓
组织消息发送大模型：
系统消息 + 用户问题 + 检索到的知识 + 历史对话
       ↓
大模型生成基于最新数据的回答
       ↓
用户获得准确的2024年分数信息
```

---

## 六、关键技术点对比

### 6.1 与教程的实现对应关系

| 教程章节 | 项目实现 | 文件位置 |
|---------|---------|---------|
| 3.2 Spring整合 | ✅ 完整 | application.yml, CommonConfig |
| 3.3 AiServices 工具类 | ✅ 完整 | @AiService 注解, ConsultantService |
| 3.4 流式调用 | ✅ 完整 | Flux<String>, webflux 依赖 |
| 3.5 消息注解 | ✅ 完整 | @SystemMessage, @UserMessage |
| 3.6 会话记忆 | ✅ 完整 + 增强 | ChatMemoryProvider, Redis 持久化 |
| 3.7 RAG 知识库 | ✅ 完整 | ContentRetriever, RediSearch |
| 3.8 Tools 工具 | ✅ 完整 | ReservationTool, @Tool |

### 6.2 会话记忆隔离实现

**原理**：使用 @MemoryId 注解 + ChatMemoryProvider

```java
// 情景 1：用户 A（memoryId="user_123"）
chat("user_123", "西北大学是211吗？")
→ 系统为 user_123 创建 ChatMemory_A
→ 对话存入 ChatMemory_A

// 情景 2：用户 B（memoryId="user_456"）
chat("user_456", "中国有哪些985高校？")
→ 系统为 user_456 创建 ChatMemory_B
→ 对话存入 ChatMemory_B

// 情景 3：用户 A 再次对话
chat("user_123", "是985吗？")
→ 系统查找 user_123 对应的记忆对象（ChatMemory_A）
→ 发送给大模型：
  问题1："西北大学是211吗？" → 回答1
  问题2："是985吗？" → （大模型根据上文知道"是"指西北大学）
```

**持久化方案**：

| 方案 | 存储位置 | 优缺点 |
|------|---------|-------|
| MessageWindowChatMemory（单机） | 内存 | ❌ 重启丢失 |
| Redis持久化 | Redis | ✅ 持久化, ✅ 分布式, ✅ 项目采用 |

---

## 七、数据库设计

### 7.1 volunteer.reservation 表

```sql
CREATE TABLE reservation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(50) NOT NULL COMMENT '考生姓名',
    gender VARCHAR(2) NOT NULL COMMENT '考生性别',
    phone VARCHAR(20) NOT NULL COMMENT '考生手机号',
    communication_time DATETIME NOT NULL COMMENT '沟通时间',
    province VARCHAR(32) NOT NULL COMMENT '考生所处的省份',
    estimated_score INT NOT NULL COMMENT '考生预估分数'
);
```

### 7.2 数据流向

```
大模型 → Tools(ReservationTool)
       ↓
ReservationService.insert(Reservation)
       ↓
ReservationMapper.insert(Reservation)
       ↓
MySQL: volunteer.reservation 表
```

---

## 八、向量数据库（RediSearch）工作原理

### 8.1 向量相似度计算

**余弦相似度公式**：

$$\cos\theta = \frac{\vec{A} \cdot \vec{B}}{|\vec{A}| \times |\vec{B}|}$$

**示例**：
- 向量 A：[1, 2]（对应文本：西北大学录取分数）
- 向量 B：[2, 1]（对应文本：西北大学分数线）

```
内积 = 1×2 + 2×1 = 4
|A| = √(1² + 2²) = √5 ≈ 2.24
|B| = √(2² + 1²) = √5 ≈ 2.24
cos θ = 4 / (2.24 × 2.24) ≈ 0.8
```

**相似度范围**：0~1
- 1.0：完全相同
- 0.5：中等相关（项目配置的阈值）
- 0.0：完全无关

### 8.2 文档分割策略

**分割参数**：`DocumentSplitters.recursive(500, 100)`

```
原始文档（2000字）：
[=========================================]

分割后（带重叠）：
片段1: [...500字...] ←100字重叠→
片段2: [...500字...] ←100字重叠→
片段3: [...400字...]

好处：
✅ 保证语义完整性
✅ 避免片段间隔离
✅ 提高检索精度
```

---

## 九、项目运行环境要求

### 9.1 外部依赖

```bash
# 1. MySQL 数据库
docker run --name mysql -d -p 3307:3306 \
  -e MYSQL_ROOT_PASSWORD=1234 mysql

# 2. Redis（仅用于会话记忆）
docker run --name redis -d -p 6379:6379 redis

# 3. RediSearch（Redis 扩展，用于向量存储）
docker stop redis
docker run --name redis-vector -d -p 6379:6379 \
  redislabs/redisearch:latest
```

### 9.2 环境变量

```bash
# Windows 设置
set API-KEY=sk_xxxxxxxxxxxxx
```

---

## 十、与教程的主要差异

| 方面 | 教程 | 项目实现 |
|------|------|---------|
| 会话记忆存储 | 内存（重启丢失） | Redis（持久化）✅ |
| 向量数据库 | 内存版本 | RediSearch（生产级）✅ |
| 前端集成 | 简单 HTML | 完整流式 UI |
| Tools 工具 | 示例 | 完整的预约系统 |
| 数据库集成 | 不涉及 | MySQL + MyBatis |
| 依赖注入 | 手动配置 | Spring 自动装配 ✅ |

---

## 十一、项目亮点

1. **完整的 LangChain4j 应用**：覆盖了框架的核心功能
2. **生产级数据持久化**：Redis 会话记忆 + RediSearch 向量库
3. **会话隔离机制**：通过 @MemoryId 为不同用户隔离对话
4. **RAG 实现**：实现了基于知识库的大模型增强
5. **Tools 工具链**：展示了大模型如何调用 Java 方法
6. **流式响应**：使用 Reactor/WebFlux 实现实时流式输出
7. **模块化设计**：清晰的分层架构

---

## 十二、未来扩展方向

```
当前系统架构
│
├─ 功能扩展
│  ├─ 多语言支持
│  ├─ 视频讲解集成
│  └─ 直播咨询预约
│
├─ 性能优化
│  ├─ 向量库分片
│  ├─ 缓存策略
│  └─ 大模型调用优化
│
├─ 安全加强
│  ├─ API 密钥轮换
│  ├─ 请求签名验证
│  └─ 审计日志记录
│
└─ 部署升级
   ├─ Docker 容器化
   ├─ Kubernetes 编排
   └─ 微服务改造
```

---

## 总结

这是一个完整、规范、生产级的 LangChain4j 应用示例，展示了如何将 AI 能力与传统 Java Web 应用无缝集成。通过会话记忆、RAG 知识库和 Tools 工具三大核心功能，实现了一个真正有价值的 AI 助手系统。
