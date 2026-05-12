# LangChain4j AI志愿填报顾问 - 部署与运行指南

## 一、快速开始

### 1.1 环境配置

#### 1. 设置 API-KEY 环境变量

**Windows (PowerShell)**
```powershell
$env:API-KEY = "your_aliyun_api_key_here"
# 验证
echo $env:API-KEY
```

**Windows (CMD)**
```cmd
set API-KEY=your_aliyun_api_key_here
```

**Linux/Mac**
```bash
export API-KEY=your_aliyun_api_key_here
```

#### 2. 启动 Docker 容器

```bash
# 启动 MySQL 数据库
docker run --name mysql -d -p 3307:3306 \
  -e MYSQL_ROOT_PASSWORD=1234 mysql

# 验证 MySQL
docker logs mysql

# 启动 RediSearch（用于向量数据库）
docker run --name redis-vector -d -p 6379:6379 \
  redislabs/redisearch:latest

# 验证 Redis
docker exec redis-vector redis-cli ping
```

#### 3. 初始化数据库

```bash
# 连接到 MySQL
mysql -h127.0.0.1 -P3307 -uroot -p1234

# 执行初始化脚本
CREATE DATABASE IF NOT EXISTS volunteer;
USE volunteer;
CREATE TABLE IF NOT EXISTS reservation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT NOT NULL COMMENT '主键ID',
    name VARCHAR(50) NOT NULL COMMENT '考生姓名',
    gender VARCHAR(2) NOT NULL COMMENT '考生性别',
    phone VARCHAR(20) NOT NULL COMMENT '考生手机号',
    communication_time DATETIME NOT NULL COMMENT '沟通时间',
    province VARCHAR(32) NOT NULL COMMENT '考生所处的省份',
    estimated_score INT NOT NULL COMMENT '考生预估分数'
);
```

### 1.2 项目启动

```bash
# 进入项目目录
cd d:\project_java\consultant

# 构建项目
mvn clean install

# 启动应用
mvn spring-boot:run

# 或直接运行 JAR
mvn package
java -jar target/consultant-0.0.1-SNAPSHOT.jar
```

### 1.3 访问应用

```
前端地址：http://localhost:8080/index.html
API 地址：http://localhost:8080/chat
```

---

## 二、工作流程演示

### 2.1 场景 1：单用户对话（会话记忆）

```bash
# 第一次请求
curl "http://localhost:8080/chat?memoryId=user_001&message=西北大学是211吗?"
返回：是的，西北大学是211工程高校...

# 第二次请求（系统自动记忆）
curl "http://localhost:8080/chat?memoryId=user_001&message=那它是985吗?"
返回：是的，西北大学也是985高校...
# 大模型基于前面的对话，理解"它"指的是西北大学
```

**会话记忆验证**
```bash
# 查看 Redis 中的对话记录
docker exec redis-vector redis-cli
> KEYS "user_001"
> GET "user_001"
# 输出：序列化的对话历史 JSON
```

### 2.2 场景 2：多用户隔离

```bash
# 用户 A 的对话链
curl "http://localhost:8080/chat?memoryId=user_A&message=浙江大学怎么样?"
curl "http://localhost:8080/chat?memoryId=user_A&message=它的录取分数?"

# 用户 B 的对话链（独立记忆）
curl "http://localhost:8080/chat?memoryId=user_B&message=清华大学怎么样?"
curl "http://localhost:8080/chat?memoryId=user_B&message=它的录取分数?"

# 两个用户的对话互不影响
```

### 2.3 场景 3：RAG 知识库查询

```bash
# 查询 2024 年最新分数线（来自知识库）
curl "http://localhost:8080/chat?memoryId=user_001&message=西北大学2024年录取分数?"

# 后台日志输出：
# 1. 检索到相关文档片段：
#    - 西北大学2024年在陕西录取分数线：580分
#    - 西北大学2024年在上海录取分数线：598分
#    - ...
# 2. 大模型基于这些片段生成回答
```

### 2.4 场景 4：预约功能（Tools）

```bash
curl "http://localhost:8080/chat?memoryId=user_001&message=我想预约一对一志愿填报指导"

# 后台流程：
# 1. 大模型理解需要调用 addReservation 函数
# 2. 返回函数调用参数：
#    - 考生姓名：小王
#    - 性别：男
#    - 手机号：13800000001
#    - 时间：2025-06-28T14:30
#    - 省份：上海
#    - 分数：580
# 3. LangChain4j 自动调用 ReservationTool.addReservation()
# 4. 数据插入 MySQL

# 验证数据
mysql -h127.0.0.1 -P3307 -uroot -p1234
> USE volunteer;
> SELECT * FROM reservation;
```

---

## 三、系统日志分析

### 3.1 启动日志检查点

```
✅ 初始化 OpenAiChatModel
✅ 初始化 OpenAiStreamingChatModel
✅ 初始化 EmbeddingModel (text-embedding-v3)
✅ 连接 Redis (host:localhost, port:6379)
✅ 初始化 ChatMemoryProvider
✅ 初始化 ContentRetriever (RediSearch)
✅ 扫描 @Tool 注解：ReservationTool
✅ 应用启动完成，访问 http://localhost:8080
```

### 3.2 对话日志分析

```log
# 日志级别：dev.langchain4j: DEBUG

# 1. 用户消息接收
2025-06-28 10:00:00 [DEBUG] Received message: "西北大学是211吗?"

# 2. 会话记忆加载
2025-06-28 10:00:01 [DEBUG] Loading ChatMemory for memoryId: user_001
2025-06-28 10:00:02 [DEBUG] Previous messages: [Question1, Answer1]

# 3. RAG 检索
2025-06-28 10:00:03 [DEBUG] Retrieving content from RediSearch
2025-06-28 10:00:04 [DEBUG] Found 3 relevant documents with scores: 0.89, 0.76, 0.58

# 4. 请求大模型
2025-06-28 10:00:05 [DEBUG] Sending request to qwen-plus
POST https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions
{
  "model": "qwen-plus",
  "messages": [
    {"role": "system", "content": "你是高考志愿填报助手小格..."},
    {"role": "user", "content": "西北大学是211吗?\n\nAnswer using: 西北大学是国家211工程..."},
  ],
  "tools": [
    {"type": "function", "function": {"name": "addReservation", ...}},
    ...
  ]
}

# 5. 流式响应
2025-06-28 10:00:06 [DEBUG] Streaming response started
2025-06-28 10:00:06 [DEBUG] Token: "是"
2025-06-28 10:00:07 [DEBUG] Token: "的，西"
2025-06-28 10:00:08 [DEBUG] Token: "北大学"
...

# 6. 保存到 Redis
2025-06-28 10:00:10 [DEBUG] Saving to Redis: user_001
```

### 3.3 故障排查

| 问题 | 日志特征 | 解决方案 |
|------|--------|---------|
| API-KEY 无效 | `401 Unauthorized` | 检查环境变量 `echo $env:API-KEY` |
| Redis 连接失败 | `Connection refused: 127.0.0.1:6379` | 启动 Redis: `docker run ... redis-vector` |
| MySQL 连接失败 | `com.mysql.cj.jdbc.exceptions.CommunicationsException` | 启动 MySQL: `docker run ... mysql` |
| 向量库未初始化 | `NullPointerException at contentRetriever` | 取消注释 `@Bean public EmbeddingStore store()` 启动一次 |

---

## 四、性能优化建议

### 4.1 会话记忆优化

```yaml
# application.yml
langchain4j:
  memory:
    max-messages: 20          # 保存最近 20 条消息
    retention-days: 7          # Redis 过期时间 7 天
```

### 4.2 RAG 检索优化

```java
// CommonConfig.java
@Bean
public ContentRetriever contentRetriever() {
    return EmbeddingStoreContentRetriever.builder()
            .embeddingStore(redisEmbeddingStore)
            .minScore(0.6)      // 从 0.5 提高到 0.6，提高精度
            .maxResults(5)      // 从 3 增加到 5，获取更多信息
            .embeddingModel(embeddingModel)
            .build();
}
```

### 4.3 流式调用优化

```java
// 前端分批处理流数据，避免 UI 卡顿
fetch('/chat?memoryId=xxx&message=xxx')
    .then(response => response.body.getReader())
    .then(reader => {
        const decoder = new TextDecoder();
        const pump = () => {
            reader.read().then(({done, value}) => {
                if (done) return;
                const text = decoder.decode(value, {stream: true});
                updateUI(text);  // 逐字显示
                pump();
            });
        };
        pump();
    });
```

---

## 五、测试用例

### 5.1 单元测试

```java
// ReservationServiceTest.java
@SpringBootTest
public class ReservationServiceTest {
    @Autowired
    private ReservationService reservationService;
    
    @Test
    void testInsert(){
        Reservation reservation = new Reservation(
            null, "小王", "男", "13800000001",
            LocalDateTime.now(), "上海", 580
        );
        reservationService.insert(reservation);
        
        Reservation found = reservationService.findByPhone("13800000001");
        assertNotNull(found);
        assertEquals("小王", found.getName());
    }
}

// 运行测试
mvn test
```

### 5.2 集成测试脚本

```bash
#!/bin/bash
# test.sh - 完整流程测试

echo "=== 开始集成测试 ==="

# 清理历史数据
redis-cli DEL "user_test"

# 测试 1：单轮对话
echo "测试 1：单轮对话"
curl -s "http://localhost:8080/chat?memoryId=user_test&message=清华大学是985吗?" | head -c 100
echo ""

# 测试 2：多轮对话（测试会话记忆）
echo -e "\n测试 2：多轮对话"
curl -s "http://localhost:8080/chat?memoryId=user_test&message=那它是211吗?" | head -c 100
echo ""

# 测试 3：预约功能
echo -e "\n测试 3：预约功能"
curl -s "http://localhost:8080/chat?memoryId=user_test&message=我想预约指导" | head -c 100
echo ""

# 验证数据入库
echo -e "\n验证 MySQL 数据"
mysql -h127.0.0.1 -P3307 -uroot -p1234 volunteer -e "SELECT * FROM reservation LIMIT 1;"

echo -e "\n=== 测试完成 ==="
```

---

## 六、部署到生产环境

### 6.1 Docker 容器化

```dockerfile
# Dockerfile
FROM openjdk:21-slim

WORKDIR /app

# 复制应用 JAR
COPY target/consultant-0.0.1-SNAPSHOT.jar app.jar

# 设置环境变量
ENV API-KEY=${API_KEY}
ENV JAVA_OPTS="-Xmx512m -Xms256m"

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
```

```bash
# 构建镜像
docker build -t consultant-ai:1.0 .

# 运行容器
docker run -d \
  --name consultant \
  -p 8080:8080 \
  -e API-KEY=your_key \
  --link redis-vector:redis \
  --link mysql:mysql \
  consultant-ai:1.0
```

### 6.2 Docker Compose 编排

```yaml
# docker-compose.yml
version: '3.8'

services:
  mysql:
    image: mysql:8.0
    environment:
      MYSQL_ROOT_PASSWORD: 1234
    ports:
      - "3307:3306"
    volumes:
      - mysql_data:/var/lib/mysql

  redis:
    image: redislabs/redisearch:latest
    ports:
      - "6379:6379"

  app:
    build: .
    ports:
      - "8080:8080"
    environment:
      API-KEY: ${API_KEY}
      SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/volunteer
      SPRING_DATA_REDIS_HOST: redis
    depends_on:
      - mysql
      - redis

volumes:
  mysql_data:
```

```bash
# 一键启动整个系统
docker-compose up -d

# 查看日志
docker-compose logs -f app

# 停止服务
docker-compose down
```

---

## 七、监控与维护

### 7.1 Redis 监控

```bash
# 连接 Redis CLI
docker exec -it redis-vector redis-cli

# 查看所有会话记忆
> KEYS "*"

# 查看特定用户的对话
> GET user_001
> TTL user_001        # 查看过期时间

# 查看向量库统计
> FT.INFO idx:*       # 显示索引信息
> FT.SEARCH idx:* * LIMIT 0 10
```

### 7.2 MySQL 监控

```bash
# 查看预约统计
mysql -h127.0.0.1 -P3307 -uroot -p1234 volunteer

mysql> SELECT COUNT(*) as 预约总数 FROM reservation;
mysql> SELECT province, COUNT(*) as 数量 FROM reservation GROUP BY province;
mysql> SELECT * FROM reservation WHERE DATE(communication_time) = CURDATE();
```

### 7.3 应用监控

```bash
# 查看内存使用
jps -l
jstat -gc <pid> 1000

# 查看线程
jstack <pid> | grep "LangChain4j"

# 性能分析（使用 JVM 代理）
java -javaagent:yourkit-agent.jar -jar app.jar
```

---

## 八、常见问题 (FAQ)

### Q1: 会话记忆保存多久？
**A**: Redis 配置中设置 TTL（Time To Live）为 1 天，用户可自定义修改 `application.yml`

### Q2: 如何更新知识库内容？
**A**: 
1. 将新的 PDF 文件放到 `resources/content` 目录
2. 删除 Redis 中的向量数据：`docker exec redis-vector redis-cli FLUSHALL`
3. 取消注释 `@Bean public EmbeddingStore store()`，重启应用
4. 向量化完成后，再注释掉 @Bean 防止每次启动都重新处理

### Q3: 如何支持多种大模型？
**A**: 
```yaml
# 支持切换大模型
langchain4j:
  open-ai:
    model-name: qwen-turbo  # 快速模式
    # model-name: qwen-plus  # 平衡模式
    # model-name: qwen-max   # 高精度模式
```

### Q4: 流式调用断断续续怎么办？
**A**: 
- 检查网络连接
- 增加 Webflux 线程池：`spring.webflux.thread-count=10`
- 调整大模型超时：`langchain4j.open-ai.timeout=60`

### Q5: Redis 内存不足怎么办？
**A**:
```bash
# 查看 Redis 内存
docker exec redis-vector redis-cli INFO memory

# 设置淘汰策略
docker exec redis-vector redis-cli CONFIG SET maxmemory-policy allkeys-lru
```

---

## 总结

这份指南涵盖了从本地开发到生产部署的全流程，遵循此指南可顺利运行完整的 LangChain4j 应用。
