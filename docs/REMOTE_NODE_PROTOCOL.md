# RM3-089 远程长期任务节点协议

远程任务解决的是：手机不可能连续在线几小时，但自动化任务可能需要。用户在自己的一台常在线服务器上运行 `tools/remote-node/rm_node.py`，手机只负责提交、轮询和取消。

## 部署

```bash
export RM_NODE_TOKEN="$(openssl rand -hex 24)"
python3 tools/remote-node/rm_node.py \
  --state /var/lib/rikkahub-node \
  --port 8787 \
  --llm-base https://api.example.com/v1 \
  --llm-key "$LLM_KEY" \
  --model gpt-4.1-mini
```

- 生产必须放在 HTTPS 反向代理后面（Caddy/Nginx）；客户端只允许 `https://`，`localhost` / `10.0.2.2` 例外用于本机调试。
- 节点只在 SQLite 里保存 token 的 SHA-256，不保存明文；令牌至少 16 位。
- 进程重启会从 `jobs` 表恢复 `QUEUED/RUNNING` 的任务，已提交的 jobId 不会重复执行。
- 撤销凭据：手机端点「撤销凭据」会调用 `POST /v1/revoke`，节点把 `revoked=1` 并取消所有活跃 job，之后所有请求 401。

## 接口

所有 `/v1/*` 请求带 `Authorization: Bearer <token>`，响应 JSON。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/healthz` | 无鉴权探活 |
| `PUT` | `/v1/jobs/{jobId}` | 提交任务；`Idempotency-Key` 必须与 body 一致。同一 jobId 重复提交返回原状态，不重复执行 |
| `GET` | `/v1/jobs/{jobId}` | 查询状态（PENDING/QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELLED/EXPIRED） |
| `POST` | `/v1/jobs/{jobId}/cancel` | 请求取消；执行器在下一个检查点停止，已取消的 job 不会写回成功 |
| `POST` | `/v1/revoke` | 撤销当前令牌并取消所有活跃 job |

提交 body：

```json
{
  "jobId": "uuid",
  "title": "每周报告",
  "prompt": "给出发给用户的任务提示词",
  "deadlineAt": 1760000000000,
  "idempotencyKey": "same-as-jobId"
}
```

## 客户端行为

- 断网/进程被杀：binding 保存 `jobId`、`lastPolledAt`、`failures`；启动后按退避继续轮询，24 小时无联系或超过 `deadlineAt` 才失败。
- 轮询间隔：30 秒起步，指数退避到 15 分钟封顶；运行中每次轮询 attempt 递增。
- 取消：先发 `POST cancel`，再删本地 token/binding；节点离线也不阻塞本地取消。
- 不跟随重定向：任何 3xx 都按失败处理，防止 Bearer token 被带到第三方 host。
- token 存在 Android Keystore AES/GCM 加密的 SharedPreferences；`remote_nodes.json` 只有 `tokenId`。
- 任务结果仍走 `AutomationReportPolicy` 校验来源/白名单，和本机执行同一口径。

## 已知边界

- 节点执行器只实现 OpenAI 兼容 `/chat/completions`；需要其他模型可在 `JobExecutor` 里替换。
- 没有多节点负载均衡/主从选举；一个 job 固定在一个节点上。
- 节点侧结果上限 100 KB，客户端读取上限 256 KB。