# 我爱你 · 梅间 1.4.4 后端

1.4.4 在查找点滴时新增「矛盾」「未和解的矛盾」「已和解的心结」等分类词。加引号的词仍按正文查找。手动保存和解新增可选的版本核对，数据库结构与 1.4.2 相同。

手势视频可选至多 30 秒，兼容旧客户端省略 `duration_ms` 时的 10 秒默认值。相机请求录制 30 秒，导入更长原视频后可选片段。导出 MP4 上限仍为 48 MiB。网关与 API 的上传配置要一起更新。见[长片验证](../验证记录.md)和[手势测试脚本](deploy/verify_long_plum.py)。

安卓展示版通过 HTTPS 连接独立的 Ubuntu 服务，手机无需开启 Mac。1.4.0 支持普通账号恢复登录。旧版客户端和示例花园沿用 24 小时会话。更新步骤见[内测服务升级](#内测服务升级)，环境说明见[内测交付](../内测交付.md)。

## Mac 本地开发

在副本的 `backend/` 目录运行。Python 3.14 已安装时可用以下命令准备独立环境。已有 `.venv` 可以直接运行第三行。

```sh
python3.14 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
.venv/bin/python -m uvicorn app.main:app --host 127.0.0.1 --port 8765 --no-access-log
```

在 Mac 打开 [健康检查](http://127.0.0.1:8765/health) 或 [接口文档](http://127.0.0.1:8765/docs)。Android Studio 模拟器的调试版通过 `http://10.0.2.2:8765` 连接同一服务。在 API 37 上首次操作可能需要允许附近设备权限。用测试密码，调试服务监听本机回环地址。

## 文件与账号

- 默认数据在 `var/dev.sqlite3`，照片和视频、指尖任务、三维文件分别在同名的 `.media/`、`.plum/`、`.portraits/` 目录。完整备份时先停相关写入进程，再一起复制数据库与这些目录。环境变量 `ILOVEYOU_DB` 可改用独立数据库文件。虚拟环境、运行数据和密钥均不提交。
- 本机 `ILOVEYOU_ENV` 默认是 `development`。注册会得到「小林」和「理想中的自己」两个独立的示例对象。演示入口为每次体验新建一个虚构账号，在服务端保存示例画像、点滴、照片和对话。退出演示后无法凭用户名找回它，长期记录请注册。设置为 `production` 时关闭演示入口和自动建对象。
- 手机内测环境为 `beta`。注册时花园为空，用户名去掉首尾空白后限 1 至 32 个字符，密码限 8 至 128 个字符且不能全为空白。1.4.0 安卓端使用 Android Keystore 保护本机普通账号登录凭证，不保存密码。若无法安全保存，本次登录仅在内存中有效。示例账号不持久登录。

## 登录与续期

以下接口均以 `/api/v1` 开头，POST 使用 JSON。时间采用 UTC。客户端把两种令牌都视为不透明字符串。仅访问令牌 `token` 可以放入 `Authorization: Bearer <token>` 请求头。刷新令牌 `refresh_token` 只在续期或撤销时放入请求体。不要将令牌、请求号或密码写入 URL 和日志。

| 接口 | 请求与结果 |
| --- | --- |
| POST `/auth/register`、`/auth/login` | 提交 `username`、`password`。注册成功返回 201，登录成功返回 200。默认返回 `user`（含 `id`、`username`）、`token`、`expires_at`，有效期 24 小时 |
| 同上，另传 `"persistent": true` | 访问令牌有效期 2 小时，额外返回 `refresh_token`、`refresh_expires_at`，刷新期限从签发起算 30 天 |
| POST `/demo` | 传 `{}`，始终返回 24 小时的临时会话 |
| GET `/auth/me` | 带访问令牌，返回账号 `id` 和 `username`。恢复登录时用它核对身份 |
| POST `/auth/refresh` | 提交 `refresh_token` 和可选的 `request_id`，无需访问令牌。成功返回 200 及完整的新凭证和账号，两种旧令牌同时失效，刷新期限重新计算 30 天 |
| POST `/auth/revoke` | 请求体同续期。撤销本次登录的两种令牌，重复撤销或令牌已失效均返回 204。若续期回包丢失，用原请求号和原刷新令牌一起撤销 |
| POST `/auth/logout` | 带有效访问令牌，传 `{}`。成功返回 204，同时撤销该会话可能持有的刷新令牌 |

### 断网和并发

同一次登录的并发请求共用一次续期。每次发起新轮换前生成随机 UUID，并将 `request_id` 连同现有凭证一起加密保存。服务端接受 16 至 128 个英文字母、数字、下划线或短横线。回包丢失或进程中断时，重发完全相同的刷新令牌和请求号，可取回原结果，期限不会延长。仅支持最近一次轮换，恢复窗口截至旧刷新令牌和新访问令牌中较早的到期时间，最长 2 小时。缺少请求号时仍能续期一次，但无法恢复丢失的结果。

已登录的请求收到 401 时，有刷新令牌的客户端先尝试续期，成功后用新令牌重试原操作一次。续期返回 401 表示凭证或重试资格已失效，需要重新登录。格式错误返回 422。断网、超时、限流或服务端异常时保留本机凭证和待重试的请求号。退出只影响当前设备这一次登录。离线退出可清除本机状态，但未送达的撤销请求无法使服务端凭证提前失效。

[会话实现](app/modules/auth/persistent.py)只保存令牌和重试凭据的摘要，以及恢复上次响应所需的随机盐和期限。轮换沿用原 `sessions.id`，不会切断指尖开梅任务，临时任务保留原有的最长 24 小时限制。下载成片仍需有效访问令牌。真实三维任务按用户先前授权独立运行，退出登录不会取消已提交的云端任务。

## 内测服务升级

以下步骤面向已配置媒体运行环境、TLS 和 systemd 的内测主机。先升级服务端，再安装新版 APK。

从 1.4.2 或 1.4.3 升到 1.4.4，仅运行时的 `app/modules/agent/recall.py` 与 `app/modules/moments/router.py` 有变化。若其余文件摘要一致，可复制当前发布目录到新目录，更新这两个文件，按原权限校验所有应用文件。队列空闲时原子切换链接、重启 API 并按第 4 步复查。保留原有服务配置、模型、授权及数据目录。以下为包含环境更新的完整部署步骤。

1. 在 `backend/` 运行[自动测试](#自动测试)。用 `bash deploy/beta-package.sh > /private/tmp/meijian-beta-1.4.4.tar.gz` 生成服务包。检查归档中包含 `app/modules/auth/persistent.py`，不要打入数据库、媒体目录或凭据文件。
2. 在主机核对当前 `beta-current` 指向、服务单元和 `beta.env`，留存旧配置及一致的 SQLite 快照。尽量在视频和三维队列空闲时切换。三维工作进程会随 API 重启，云端提交尚未收到任务编号时中断可能导致受理状态不明。
3. 将归档解到新的 `/opt/meijian-media/releases/beta-1.4.4-<批次>/`。比对确认配置后，在该目录运行 `sudo bash deploy/install-beta.sh`。[安装脚本](deploy/install-beta.sh)会更新 `beta.env`、服务单元、网关配置及 `beta-current` 链接，并重启 API 和网关。三维工作进程的授权与启用见[三维配置](../三维时光档案/README.md#ubuntu-内测环境)，梅团模型服务见[梅团环境](../梅团智能体/开发步骤与提示词.md)。
4. API 启动自动增建 `session_refresh`，保留已有账号和会话。长期登录的 `sessions.expires_at` 是整组期限，`session_refresh.access_expires_at` 是本次访问期限。检查本机与 HTTPS 的 `/health`，分别核查 API、网关、三维和梅团服务。使用虚构账号验证登录、续期、旧令牌失效、撤销和示例花园。仅健康检查通过无法验证登录恢复。
5. 如需回退，恢复原发布链接、配置及单元，重新加载 systemd 并重启关联服务。保留新增表、最新点滴和三维额度账本。旧服务无法使用 1.4.0 签发的长期会话，用户需重新登录。

## API

下表路径以 `/api/v1` 开头，均通过请求头 `Authorization: Bearer <token>` 验证会话。错误消息在 `detail`。表中 `rid` 为本账号下的关系 ID，`mid` 为点滴 ID。

| 操作 | 输入与结果 |
| --- | --- |
| GET、POST `/relationships` | 读取列表或用 `display_name, kind` 新建对象。类型为 `other` 或 `ideal_self` |
| GET `/garden/{rid}` | 一次获取本人画像、对象画像、树与倒序点滴，键名为 `me, you, tree, moments` |
| GET `/garden/{rid}/history` | 返回按时间排列的生长回放 `items`。每一帧有 `date, title, text, tree`，末帧的 `tree` 与花园一致 |
| GET、POST `/profiles/{id}` | 0 为本人，其他为关系 ID。读取或全量保存 `emoji, outfit, bio, ideal, strengths[], growth[]` |
| GET、POST `/profile-extras/{subject}` | 0 为本人，其他为关系 ID。单独读取或保存造型、衣橱、标签和榜样标记，参见[双人画像](#双人画像) |
| GET、POST `/practices/{rid}` | 读取本关系的练习列表 `items` 或新建一项练习 |
| POST `/practices/{rid}/{practice_id}/events` | 关联点滴、更新进度、修改目标或删除练习，参见[练习与点滴](#练习与点滴) |
| POST `/media`、GET `/media/{id}` | 原始二进制请求体，设置准确的 Content-Type。视频上限 128 MiB，图片上限 48 MiB，返回 `id`。下载支持 Range |
| POST `/moments/{rid}` | 类型 `kind` 为 `daily`、`sweet` 或 `conflict`。文字 `text` 和附件 `media_id` 至少一项，`effect` 记录展示效果。`client_id` 是本次发帖唯一标识，重试时连同原内容重发 |
| POST `/moments/{mid}/repair`、`/moments/{mid}/delete` | 矛盾记录可写入 `repair`。可选的 `expected_repair` 传编辑前的原文，未和解时传空串。不同内容已被其他设备写入时返回 409，重新读取并核对后再提交。手动重试同一结果不会重复写入。梅团的 `only_if_unrepaired` 仍优先。旧版省略条件时保持兼容。删除时清空内容并清除绑定的媒体，保留幂等键防止迟到的重试恢复原文 |
| POST `/film/{rid}` | 仅用于 Mac 小影，手机内测服务未开放。按 `ids` 顺序选取 1 到 5 条不同的点滴。可选 `title` 最长 24 字，`captions` 默认开启，成功直接返回 `video/mp4` |
| POST `/photo-style` | 传入不超过 180 字的 `text`。本机模型或关键词选择色调、贴纸、景深，不向外部转发 |
| POST `/polish` | 传入 `text, kind`，返回 `text, source` 供预览，采纳后再发布 |
| GET、POST `/chat`、POST `/chat/clear` | 读取账号级 `items, configured, provider, tools`。发送 `text`，可传 `relationship_id`、`tool` 和和解用的 `moment_id`。按对象筛选模型上下文。清空时删除聊天、摘录和建议，不影响已保存的练习和点滴 |
| POST `/water/{rid}` | 每个账号每天每棵树浇一次水。已共养时，伙伴的树也获一次水分 |
| GET `/link/{rid}` | 返回伙伴用户名、`pair_id` 和双方私信；未连接时伙伴名为空 |
| POST `/link/{rid}/invite`、`/join` | 生成一次性八位邀请码，15 分钟有效，新码替换旧码。另一账号选中自己的对象，调用同一路径下的 `join` 并提交 `code` |
| POST `/link/{rid}/message`、`/leave` | 提交 `text` 与可选 `pair_id`。解绑时删除双方配对及该对话，未使用的邀请码一并作废 |

授权按登录账号和记录所属关系检查。共养仅交换用户名、私信和浇水贡献。双方的画像、相册、日记、AI 对话、成长分数与苔点都属于各自的花园。单次媒体只可绑定一条点滴。服务启动时清理超过 24 小时未使用的附件。

## 双人画像

服务启动时补建 [profile_extras、practices 和 practice_events 三张表](app/db/frames.py)。已有账号可直接使用，旧客户端保存六个原画像字段不会覆盖新数据。新建示例花园后，可以查看本人、小林和理想自我的示例造型。共养双方各自填写自己的两份画像，接口不会读取伙伴的画像或练习。扩展数据不进入梅树计分或生长回放。

[画像扩展](app/modules/me/extras.py)按会话账号和主体编号保存。先 GET 读取 `revision, avatar, wardrobe, tags, inspiration`。未保存时返回版本 0、空衣橱和标签、空造型 `null`，不会写库。编辑后将 `revision` 改名为 `base_revision`，连同其余字段一起 POST。提交的是完整扩展，省略的字段恢复默认值。保存成功返回递增后的版本及完整内容。遇到 409 时保留本地修改，重新读取后比对，避免直接覆盖其他设备的编辑。

下面展示首次为小林保存一个造型和一枚标签的请求体。已保存过的示例账号需按实际读取结果编辑。

```json
{
  "base_revision": 0,
  "avatar": {"version": 1, "style": "chibi", "glasses": 1, "prop": "camera", "propTagId": "light"},
  "wardrobe": {},
  "tags": [{
    "id": "light", "label": "出片担当", "category": "skill", "source": "library",
    "perspective": "observed", "pinned": true, "topic": "photography",
    "note": "那天下午，你绕到树的另一边，等阳光照透了花瓣。"
  }],
  "inspiration": false
}
```

- `avatar` 只收可编辑的造型参数。风格为 `illustration`、`manga`、`chibi` 或 `emoji`。部件和色板用整数编号，身形用 1 至 5 档。原照、脸部坐标、身高体重原值不属于接口字段。此接口与点滴媒体上传和三维时光档案相互独立。
- `wardrobe` 是搭配名称到造型参数的映射，最多 6 套。当前造型的非空 `propTagId` 必须指向本人这份画像内的标签。衣橱中的搭配要清空该引用，以便标签删除后仍能试穿。
- 每人最多 32 枚标签、2 枚置顶。同一画像内的标签编号和名称各自唯一，名称去掉开头的井号与空白后限 80 字，`note` 限 500 字。兴趣主题用 `topic`，偏好用 `axis` 和 `side`。答题仅保留已采纳的标签及来源、版本，接口不收原始答案。榜样标记仅允许在 `other` 关系上开启。

### 练习与点滴

[练习接口](app/modules/me/practices.py)只处理当前账号名下的指定关系。GET 按新建顺序从新到旧返回练习。新建时提交非空 `client_id` 和最长 500 字的 `title`，纯文字练习默认从 0 到 1。三步练习可用下列请求体，每一步最多 200 字。

```json
{
  "client_id": "photo-practice-1", "title": "试着给同一枝梅花找光",
  "steps": ["拍清一枝花", "换两个方向试光", "用三张照片讲故事"],
  "start": 1, "target": 2, "observed": 3
}
```

创建成功返回练习编号 `id`、版本 `revision`（初始为 1）、当前进度 `current`、暂停状态 `paused`、已关联的 `moment_ids` 和历程 `events`，以及题目和刻度。榜样位置 `observed` 可为空，练习只按自己选择的目标 `target` 推进。

向对应练习的 `events` 路径提交操作。例如首次确认一步时发送 `{"client_id":"step-1","base_revision":1,"action":"complete"}`。成功返回更新后的练习，删除时仅返回 `id` 和 `deleted`。

| 操作 | 规则 |
| --- | --- |
| `link`、`unlink` | 另传同一关系下未删除的 `moment_id`。关联只存编号，发布或关联点滴均不会自动完成练习 |
| `complete`、`undo` | 完成一次加一步，达到目标后停止。撤销一次退一步，不能低于起点 |
| `pause`、`resume` | 暂停时不能完成新的一步，恢复后可继续 |
| `target` | 另传 `target`，仅三步练习可调整，取 1 到 3 且不得低于当前进度 |
| `delete` | 清除练习内容和历程，保留防止重试重建的标记，原点滴不受影响 |

每次创建或操作都要用新的 `client_id`，网络重试则复用原编号和原请求。创建编号在同一关系内唯一，操作编号在同一练习内唯一。重复请求返回该次操作的结果，内容不同或提交了过期版本会返回 409。删除点滴时在同一事务里清除历程中的点滴引用，更新关联练习的版本，保留已确认的进度。客户端需刷新练习后再操作。

## 指尖开梅

[联调环境](../指尖开梅/服务器准备.md)在独立 SQLite 库上运行。新客户端上传媒体时同时传 `X-Relationship-Id` 和 `Idempotency-Key`，幂等重试返回原回执，旧客户端可省略两者。照片验证解码，视频只探测首帧。通过 `GET /relationships/{rid}/moments` 按 `q`、`date`、`kind`、`cursor` 筛选，单条追加 `/{mid}`。手势任务使用独立的[清单和保存接口](../指尖开梅/README.md#6-接入点滴与任务生命周期)，由[单任务队列](app/modules/moments/plum_worker.py)调度。

Mac 联调环境位于 `var/plum`。从项目根目录运行本机启动脚本时会自动发现。直接启动 Uvicorn 时，在 backend 目录设置以下参数。服务端只读取本地模型。

```sh
export PLUM_PYTHON="$PWD/var/plum/venv/bin/python"
export PLUM_MODEL_DIR="$PWD/var/plum/models"
.venv/bin/python -B -m unittest discover -s tests -p 'test_plum_jobs.py' -v
"$PLUM_PYTHON" -B -m unittest discover -s tests -p 'test_plum_engine.py' -v
```

## 三维时光档案

以下是梅间内部接口，使用当前会话和关系权限。示例由本地线程制作。真实生成使用独立的 [TokenHub 工作进程](app/modules/portraits/cloud_worker.py)，需要单独授权并启动，未配置时仍可读已保存的模型。参见[本机和 Ubuntu 配置](../三维时光档案/README.md)。

| 操作 | 行为 |
| --- | --- |
| GET `/relationships/{rid}/moments?photos_only=true` | 用原帖分页规则选取照片，沿用原有游标 |
| GET `/relationships/{rid}/portraits` | 返回模式 `sample`、`disabled` 或 `hunyuan`，以及任务、收藏和预计剩余免费次数 `remaining` 和是否允许用尽后继续 `paid_continuation`。该数字不读取腾讯云余额。日期支持年月日、年份、空串 |
| POST `/relationships/{rid}/portraits` | 带上 `client_id`（UUID）、`moment_id`、`media_id`、`captured_on` 和 `frame`。构图含顺时针 `rotation` 和旋转后归一化 `left, top, right, bottom`。真实模式需要单次确认。启用按量继续时展示费用提示并发送 `consent=hy-3d-3.6-flash-paid-v2`，仅限免费时用 `hy-3d-3.6-flash-v1`。示例不得传。相同请求复用原 UUID 并返回 202 |
| GET `/relationships/{rid}/portraits/{key}` | 读取同一次任务的最新状态。预览最长保留 24 小时 |
| GET `/relationships/{rid}/portraits/{key}/cover` 或 `/model` | 重新核对原帖、图片和账号后返回私有 JPEG 封面或自包含 GLB。只允许读取待预览及已保存的文件 |
| POST `/relationships/{rid}/portraits/{key}/save` | 确认收藏，用新版本替换同一原帖的旧收藏 |
| POST `/relationships/{rid}/portraits/{key}/discard` | 取消任务或丢弃本次预览，保留旧收藏 |
| POST `/relationships/{rid}/portraits/{key}/delete` | 删除本档案及其待处理版本，保留原帖。删除原帖时也会联动撤销档案 |

手机内测版对所有注册账号开放。每个账号同时最多一份，最多三份在途。工作进程按任务逐一核对照片和点滴归属，再轮询各自的远端任务。共享次数在提交前预留，发出时转入累计账本。默认在达到上限、到期或云端额度耗尽时暂停。内测进程设置 `MEIJIAN_PORTRAIT_PAID_CONTINUATION=1` 后，`portrait_paid_continuation` 记录与共享进程一致的心跳，免费计数归零时仍允许新提交。旧客户端提交会返回 409，提示升级。腾讯云按量服务由管理员另行开通，云端拒绝不会自动重发。

启动时自动建表。在原有 `portrait_sample_gardens` 和 `portrait_takes` 之外增加 `portrait_shared_generator`（内测共享额度、截止时间、停用状态与心跳）、`portrait_generator`（本机单账号心跳）与 `portrait_cloud_jobs`（授权版本、后台阶段、提交时间、任务 ID），已有档案无需重建。对外只返回阶段 `phase`，不返回供应商任务编号和签名链接。接收响应前先持久化提交标记。已取得任务 ID 时重启只查进度，未取得时按受理不明处理。未发出的任务在 5 分钟后失效。预览最长 24 小时，保存后可继续回看。

默认文件目录是 `var/dev.sqlite3.portraits/`，随 `ILOVEYOU_DB` 变化。备份时停止两个进程，将数据库、媒体和此目录一并复制。恢复历史备份前核对云端用量，避免回滚本地次数或恢复过时的任务。示例账号退出后会回收其模型和封面，正式模式仍会清理过期预览。

## 梅间小影

例如在当前关系下选择三条记录，调用 `POST /api/v1/film/{rid}` 并传入以下 JSON。示例 ID 需换成当前花园里实际存在的点滴 ID。

```json
{"ids":[7,3,9],"title":"第一次一起去赏梅","captions":true}
```

[本地渲染器](film/main.swift) 使用 Mac 自带的 AVFoundation 和 Core Graphics。输出为 720 × 1280 像素、每秒 24 帧的无声 H.264 竖屏 MP4，时长约 7 至 21 秒。照片随画面缓慢推进，短片从选定封面处取最多四秒，靠近片尾时会往前取。纯文字点滴会排成信笺。开启字幕时摘录正文，纯文字的已和解记录会附上「后来」。关闭字幕时保留片名、日期、心情与画面。

- 在 Mac 上安装 Xcode Command Line Tools，保留同一副本的 `android/app/src/main/res/` 中的字体与插画。首次生成或 Swift 源码变更后会自动编译并缓存到 `var/render/`，无需安装 FFmpeg。非 Mac 的开发环境生成小影会返回 501。内测服务不注册这个接口，视频互动使用指尖开梅。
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

手机端的梅团使用服务器 Qwen3-4B。仅在 beta 环境且 `MEIJIAN_AGENT_QWEN=1` 时开启，固定访问同机回环端口 18768，不使用云端密钥。模型不可用时显示实际的规则或知识来源。手机端日记润色和照片选效果仍用规则。

[梅团开发步骤与提示词](../梅团智能体/开发步骤与提示词.md) 记录了 Ubuntu 安装、来源与开关、知识库、工具边界、恢复和验收。下表适用于 Mac 开发环境，更换启动参数后需重启服务。

| 启动方式 | 文本去向 |
| --- | --- |
| [本机启动脚本](../本机启动.py) | 优先尝试加载 Mac 上的 Qwen。启动失败时直接使用内置规则，启动脚本会移除云端密钥 |
| 手动启动并设置 `MEIJIAN_LOCAL_AI=1` | 只调用 Mac 回环地址 `http://127.0.0.1:8766/v1/chat/completions` 上的 `meijian-qwen`，忽略 DeepSeek。需要先启动本机模型服务 |
| 手动启动，关闭本机模型并提供 `DEEPSEEK_API_KEY` | 将文本发送给 DeepSeek 的 HTTPS 接口。默认模型 `deepseek-flash`，可用 `DEEPSEEK_MODEL` 覆盖。参见 [DeepSeek 官方文档](https://api-docs.deepseek.com/) |
| 手动启动且未启用模型 | 直接使用内置规则 |

模型只接收文字。聊天会带上当前消息和最多前四轮对话，润色会带上当前草稿和文风指令。模型接口超时、本机服务中断或未返回有效结果时，两项功能都退回内置规则，不会转发到其他模型。`GET /chat` 的 `provider` 表示当前配置，每次实际回复的 `source` 会标出「本机 Qwen」「DeepSeek」「本地陪伴」或「本地润色」。

## 自动测试

在 `backend` 目录用隔离数据库和回环端口复测[登录与续期](tests/test_refresh.py)。覆盖旧库升级、摘要存储、两种期限、并发轮换、丢包和重启后的同请求重试、慢请求复核及撤销。第二条命令复测[双人画像与练习](tests/test_frames.py)、原账号、花园、计分和回放。

```sh
MEIJIAN_LOCAL_AI=0 PYTHONPATH=tests .venv/bin/python -B -m unittest -v test_refresh test_api test_beta test_companion test_media_limits test_film.FilmSnapshotTest
PYTHONPATH=tests .venv/bin/python -m unittest -v test_api test_garden test_growth test_history test_frames
```

运行完整回归时，先按上面的指尖开梅说明设置媒体环境。

```sh
MEIJIAN_LOCAL_AI=0 .venv/bin/python -m unittest discover -s tests -v
```

测试使用临时数据库和随机本机端口，子进程关闭外部模型调用。覆盖并发注册与发帖、过期和撤销、画像隔离、删除附件、视频字节范围、共养邀请码、私信、浇水、解除配对、离线陪伴与演示账号。Mac 上还会用演示照片、演示视频和文字实际导出五条点滴组成的无声小影。
