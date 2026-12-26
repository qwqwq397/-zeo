# 我爱你 · 梅间 | Mac 本地服务

在副本的 `backend/` 目录运行。Python 3.14 已安装时可用以下命令准备独立环境。已有 `.venv` 可以直接运行第三行。

```sh
python3.14 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
.venv/bin/python -m uvicorn app.main:app --host 127.0.0.1 --port 8765 --no-access-log
```

在 Mac 打开 [健康检查](http://127.0.0.1:8765/health) 或 [接口文档](http://127.0.0.1:8765/docs)。Android Studio 模拟器的调试版通过 `http://10.0.2.2:8765` 连接同一服务。在 API 37 上首次操作可能需要允许附近设备权限。用测试密码，调试服务监听本机回环地址。

## 文件与账号

- 默认数据在 `var/dev.sqlite3`，照片和视频在相邻的 `var/dev.sqlite3.media/`。备份时先停服，再一起复制这两处。环境变量 `ILOVEYOU_DB` 可改用独立数据库文件。虚拟环境、运行数据和密钥均不提交。
- 本机 `ILOVEYOU_ENV` 默认是 `development`。注册会得到「小林」和「理想中的自己」两个独立的示例对象。演示入口为每次体验新建一个虚构账号，在服务端保存示例画像、点滴、照片和对话。退出演示后无法凭用户名找回它，长期记录请注册。设置为 `production` 时关闭演示入口和自动建对象。
- 服务端会话有效期 24 小时，App 令牌保存在内存。在线退出会撤销本次会话。离线退出只清理客户端，原会话在到期前仍可能有效。

## API

以下路径都以 `/api/v1` 开头。除注册、登录与演示外，均通过请求头 `Authorization: Bearer <token>` 验证会话。错误消息在 `detail`。表中 `rid` 为本账号下的关系 ID，`mid` 为点滴 ID。

| 操作 | 输入与结果 |
| --- | --- |
| POST `/auth/register`、`/auth/login`、`/demo` | 前两项使用 `username` 和 `password`，演示传空对象。返回 `user, token, expires_at` |
| GET `/auth/me`、POST `/auth/logout` | 查询本人，退出成功返回 204 |
| GET、POST `/relationships` | 读取列表或用 `display_name, kind` 新建对象。类型为 `other` 或 `ideal_self` |
| GET `/garden/{rid}` | 一次获取本人画像、对象画像、树与倒序点滴，键名为 `me, you, tree, moments` |
| GET `/garden/{rid}/history` | 返回按时间排列的生长回放 `items`。每一帧有 `date, title, text, tree`，末帧的 `tree` 与花园一致 |
| GET、POST `/profiles/{id}` | 0 为本人，其他为关系 ID。读取或全量保存 `emoji, outfit, bio, ideal, strengths[], growth[]` |
| POST `/media`、GET `/media/{id}` | 原始二进制请求体，设置准确的 Content-Type。上限 48 MiB，返回 `id`。下载支持 Range |
| POST `/moments/{rid}` | 类型 `kind` 为 `daily`、`sweet` 或 `conflict`。文字 `text` 和附件 `media_id` 至少一项，`effect` 记录展示效果。`client_id` 是本次发帖唯一标识，重试时连同原内容重发 |
| POST `/moments/{mid}/repair`、`/moments/{mid}/delete` | 矛盾记录可写入 `repair`。删除时清空内容并清除绑定的媒体，保留幂等键防止迟到的重试恢复原文 |
| POST `/film/{rid}` | 按 `ids` 顺序选取 1 到 5 条不同的点滴。可选 `title` 最长 24 字，`captions` 默认开启，成功直接返回 `video/mp4` |
| POST `/photo-style` | 传入不超过 180 字的 `text`。本机模型或关键词选择色调、贴纸、景深，不向外部转发 |
| POST `/polish` | 传入 `text, kind`，返回 `text, source` 供预览，采纳后再发布 |
| GET、POST `/chat`、POST `/chat/clear` | 读取本账号的 `items, configured, provider`，对话不随关系切换。发送 `text`，获取回复与来源，清空时删除本账号的所有对话 |
| POST `/water/{rid}` | 每个账号每天每棵树浇一次水。已共养时，伙伴的树也获一次水分 |
| GET `/link/{rid}` | 返回伙伴用户名、`pair_id` 和双方私信；未连接时伙伴名为空 |
| POST `/link/{rid}/invite`、`/join` | 生成一次性八位邀请码，15 分钟有效，新码替换旧码。另一账号选中自己的对象，调用同一路径下的 `join` 并提交 `code` |
| POST `/link/{rid}/message`、`/leave` | 提交 `text` 与可选 `pair_id`。解绑时删除双方配对及该对话，未使用的邀请码一并作废 |

授权按登录账号和记录所属关系检查。共养仅交换用户名、私信和浇水贡献。双方的画像、相册、日记、AI 对话、成长分数与苔点都属于各自的花园。单次媒体只可绑定一条点滴。服务启动时清理超过 24 小时未使用的附件。

## 梅间小影

例如在当前关系下选择三条记录，调用 `POST /api/v1/film/{rid}` 并传入以下 JSON。示例 ID 需换成当前花园里实际存在的点滴 ID。

```json
{"ids":[7,3,9],"title":"第一次一起去赏梅","captions":true}
```

[本地渲染器](film/main.swift) 使用 Mac 自带的 AVFoundation 和 Core Graphics。输出为 720 × 1280 像素、每秒 24 帧的无声 H.264 竖屏 MP4，时长约 7 至 21 秒。照片随画面缓慢推进，短片从选定封面处取最多四秒，靠近片尾时会往前取。纯文字点滴会排成信笺。开启字幕时摘录正文，纯文字的已和解记录会附上「后来」。关闭字幕时保留片名、日期、心情与画面。

- 在 Mac 上安装 Xcode Command Line Tools，保留同一副本的 `android/app/src/main/res/` 中的字体与插画。首次生成或 Swift 源码变更后会自动编译并缓存到 `var/render/`，无需安装 FFmpeg。其他系统可运行其余 API，生成小影会返回 501。
- 选择 Mac 可解码的媒体，推荐 JPEG 和 H.264 MP4，视频像素总数上限为 4096 × 2304。上传成功的 WebM 等格式可能无法导出。单个服务进程同一时间制作一段，忙碌返回 429，渲染超过 32 秒返回 504。
- 全程本机制作，返回前复查会话、点滴归属及和解内容。临时工作目录在请求结束前清除，服务端不保存成片。保存到相册后，导出的视频由用户自行管理。

## 梅树的生长

[生长计算](app/modules/plants/growth.py) 每次按现有记录重算，修复和删除直接反馈到树上。这里的「亲密」是表达和修复的可视化，分值不能替代用户对关系的判断。按北京时间计日，单日记录深度最多 12 分，温暖表达最多 16 分。中文关键词只用于有限加分，排除部分常见否定，不做心理诊断。

- **用心**共 100 分。两张画像各占 16 分，综合考虑装扮、文字和标签。记录深度占 40 分，文字细节、感受或需要、影像和修复都有贡献。同日同类重复文本不重复奖励，同日多条递减。记录天数占 16 分，浇水占 12 分，按北京时间换日。
- **亲密**从 40 起步。日常、甜蜜和已修复的事件分别加 2、6 和 8，表达倾听或感谢再加 2，此部分最多 48。画像和浇水分别最多加 6。每个未解开的结减 8，最多减 40。
- **枝叶与花朵**随用心从 1 到 5 级，叶子从 6 到 72 片。花朵受用心和亲密共同影响，范围 5 到 40 朵。每个未修复的矛盾对应一个苔点。奖励按初见、首次记录、三日记录、修复、五次浇水、双人共养和满枝解锁。

### 生长回放

回放从「初见」开始。有画像内容时再展示一帧「画像」，这两帧的日期为空。之后按北京时间合并当天的点滴和浇水，日期格式为 `YYYY.MM.DD`。超过十个有记录的日期时，取首日、末日和均匀分布的八天。未展示日期的记录和浇水仍计入后续生长。

每帧使用花园的同一套算法重算，最多十二帧。文字取当天最后一条点滴的正文或和解内容，最多 80 字。只有浇水的日期显示当天和累计次数。回放沿用当前画像与和解状态，删除的点滴也会从回放中消失。共养标记和本人今日是否浇水仅在末帧反映。只有关系所属账号可以读取回放，读取不产生新记录。

## 文字辅助

聊天和润色使用同一套选择规则。更换启动参数后需重启服务。

| 启动方式 | 文本去向 |
| --- | --- |
| [本机启动脚本](../本机启动.py) | 优先尝试加载 Mac 上的 Qwen。启动失败时直接使用内置规则，启动脚本会移除云端密钥 |
| 手动启动并设置 `MEIJIAN_LOCAL_AI=1` | 只调用 Mac 回环地址 `http://127.0.0.1:8766/v1/chat/completions` 上的 `meijian-qwen`，忽略 DeepSeek。需要先启动本机模型服务 |
| 手动启动，关闭本机模型并提供 `DEEPSEEK_API_KEY` | 将文本发送给 DeepSeek 的 HTTPS 接口。默认模型 `deepseek-flash`，可用 `DEEPSEEK_MODEL` 覆盖。参见 [DeepSeek 官方文档](https://api-docs.deepseek.com/) |
| 手动启动且未启用模型 | 直接使用内置规则 |

模型只接收文字。聊天会带上当前消息和最多前四轮对话，润色会带上当前草稿和文风指令。模型接口超时、本机服务中断或未返回有效结果时，两项功能都退回内置规则，不会转发到其他模型。`GET /chat` 的 `provider` 表示当前配置，每次实际回复的 `source` 会标出「本机 Qwen」「DeepSeek」「本地陪伴」或「本地润色」。

## 自动测试

```sh
MEIJIAN_LOCAL_AI=0 .venv/bin/python -m unittest discover -s tests -v
```

测试使用临时数据库和随机本机端口，子进程关闭外部模型调用。覆盖并发注册与发帖、过期和撤销、画像隔离、删除附件、视频字节范围、共养邀请码、私信、浇水、解除配对、离线陪伴与演示账号。Mac 上还会用演示照片、演示视频和文字实际导出五条点滴组成的无声小影。
