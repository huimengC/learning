# 在线消息推送（SSE）

`GET /messages/stream`，请求头 `authorization: <原有登录token>`。
用户只能订阅自己的消息，身份取自现有Redis登录态，不接受userId选择接收人。匿名/失效token返回401。

关注作者发布笔记后，先沿用原逻辑保存笔记并写入粉丝Redis Feed收件箱，再向本实例在线粉丝连接发送：

```text
event:blog.published
data:{"blogId":123,"authorId":7,"title":"新的探店笔记"}
```

同一用户多个页面均可接收。连接建立时发送`connected`注释，每25秒发送心跳注释；断开、超时或应用关闭时清理连接。连接最长15分钟，结束后客户端重新携带登录token连接。

浏览器原生EventSource无法设置现有authorization头，使用fetch读取流；不要把token放入URL：

```javascript
const controller = new AbortController();
const response = await fetch('/messages/stream', {
  headers: { authorization: token },
  signal: controller.signal
});
if (!response.ok) throw new Error(`订阅失败: ${response.status}`);
const reader = response.body.getReader();
const decoder = new TextDecoder();
let buffer = '';
while (true) {
  const { value, done } = await reader.read();
  if (done) break;
  buffer += decoder.decode(value, { stream: true });
  let boundary;
  while ((boundary = buffer.indexOf('\n\n')) !== -1) {
    const frame = buffer.slice(0, boundary);
    buffer = buffer.slice(boundary + 2);
    const data = frame.split('\n').find(line => line.startsWith('data:'));
    if (data) console.log(JSON.parse(data.slice(5)));
  }
}
// 页面卸载时调用 controller.abort()。展示title时使用textContent。
```

这是单实例的在线提示，无离线通知表、已读状态、消息重放或跨实例广播；离线/断线期间通过原`GET /blog/of/follow`查询Feed。数据库发布与Redis Feed依然沿用原逻辑，并非新增跨资源事务。上线代理时关闭SSE缓冲，读超时应大于心跳间隔。

## 参考映射

| 本次文件 | 实际参考文件与借鉴点 | 适配与未采用部分 |
| --- | --- | --- |
| `message/MessagePushService.java` | dromara/RuoYi-Vue-Plus `ruoyi-common/ruoyi-common-sse/src/main/java/org/dromara/common/sse/core/SseEmitterManager.java`：connect/sendMessage/sseMonitor、回调清理、多连接 | 使用现有Spring MVC SseEmitter；以唯一连接ID平铺存储避免旧连接回调误删新连接；不复制Sa-Token、Redis广播、24小时连接和空catch |
| `message/MessageController.java` | 上述连接入口；RuoYi/yudao认证上下文模式；本项目UserHolder | 仅开放当前用户订阅，沿用现有authorization头，不允许指定接收人或匿名广播 |
| `service/impl/BlogServiceImpl.java` | 本项目saveBlog原Feed写扩散实现 | Feed写入后通知在线粉丝；不替换原Feed，不引入MQ或新表 |
| `utils/RefreshTokenInterceptor.java` | Spring Framework `spring-webmvc/.../AsyncHandlerInterceptor.java#afterConcurrentHandlingStarted` | SSE释放Servlet线程前清理UserHolder；保留同步完成清理，避免登录身份泄漏到复用线程 |
| `message/MessagePushTest.java` | 本项目VoucherAuthenticationTest的真实MVC/拦截器装配；上游SSE会话生命周期 | 校验匿名401、接收人隔离、多标签页和异步线程清理；Redis认证使用明确Mock，另做真实HTTP发布验证 |
| 本文 | 上述代码及实际HTTP收发结果 | 记录接口、客户端读取方式和能力边界 |

上游实际源码：[SseEmitterManager](https://github.com/dromara/RuoYi-Vue-Plus/blob/master/ruoyi-common/ruoyi-common-sse/src/main/java/org/dromara/common/sse/core/SseEmitterManager.java)、[AsyncHandlerInterceptor](https://github.com/spring-projects/spring-framework/blob/main/spring-webmvc/src/main/java/org/springframework/web/servlet/AsyncHandlerInterceptor.java)。

实现前MessagePushTest因缺少消息类失败；实现后MessagePushTest与VoucherAuthenticationTest共8项通过。真实HTTP验证记录在本机`E:/refactor-evidence/message-push-http.json`，部署使用Java17。
