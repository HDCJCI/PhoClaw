# 发布说明（Releases）

这个目录放的是 **GitHub Releases 页面用的正文**，每个版本一份，文件名就是 tag 名：

```
docs/releases/
├── README.md      ← 你正在看的这份：索引 + 发布流程
├── v2.3.3.md      ← tag v2.3.3 的 Release 正文，整段粘进 GitHub 即可
├── v2.3.2.md      ← 上一版
├── v2.3.1.md      ← 再上一版
├── v2.3.0.md      ← 再上一版
├── v2.2.0.md      ← 再上一版
├── v2.1.0.md      ← 再上一版
├── v2.0.0.md      ← 再上一版
├── v1.11.3.md     ← 上一版
└── v1.11.2.md     ← 再上一版
```

和 `CHANGELOG.md` 的分工：

| 文件 | 给谁看 | 写什么 |
|---|---|---|
| `CHANGELOG.md` | 想查「哪一版改了什么」的人 | 全部 30 个版本，按新增 / 修复 / 变更分类，一条不落 |
| `docs/releases/v2.0.0.md` | 打开 Releases 页面的访客 | 只讲**这一版**：亮点、升级注意、已知限制、校验值 |

Release 正文不复述完整变更列表 —— 那是 CHANGELOG 的活。它回答的是「我该不该升、升了会怎样」。

---

## 当前版本

**v2.3.3** · 2026-12-19 · versionCode 31

> 接入 Shizuku：本机命令可以以 ADB（shell）权限执行了。

| 项 | 值 |
|---|---|
| 正文 | [`v2.3.3.md`](v2.3.3.md) |
| 附件 | `PhoClaw-v2.3.3.apk` |
| 大小 | 13,101,628 字节（12.5 MiB） |
| MD5 | `cf81a996949b74dfab14b7cc00f9aa1e` |
| SHA-256 | `80488a157495e7d2f2b88513fa7d8118f98ca4e802ccbfb96bbf9f03873d3540` |

---

## 版本索引

| 版本 | 日期 | 主题 | versionCode | 正文 |
|---|---|---|---|---|
| **2.3.3** | 2026-12-19 | Shizuku 提权本机命令 | 31 | [v2.3.3.md](v2.3.3.md) |
| 2.3.2 | 2026-12-19 | 设置首页瘦身 | 30 | [v2.3.2.md](v2.3.2.md) |
| 2.3.1 | 2026-12-13 | 备份补上代理配置 | 29 | [v2.3.1.md](v2.3.1.md) |
| 2.3.0 | 2026-12-13 | 网络代理设置 | 28 | [v2.3.0.md](v2.3.0.md) |
| 2.2.0 | 2026-12-13 | 正式签名 + 包名归位 | 27 | [v2.2.0.md](v2.2.0.md) |
| 2.1.0 | 2026-12-13 | 数据导出与导入 | 26 | [v2.1.0.md](v2.1.0.md) |
| 2.0.0 | 2026-11-27 | 精确替换 + 红绿 diff + 撤销 | 25 | [v2.0.0.md](v2.0.0.md) |
| 1.11.3 | 2026-11-26 | 流式 Markdown + 滚动修正 | 23 | [v1.11.3.md](v1.11.3.md) |
| 1.11.2 | 2026-11-26 | 明文 HTTP + 报错人话化 | 22 | [v1.11.2.md](v1.11.2.md) |
| 1.11.1 | 2026-11-26 | 提示词改为「自定义 + 自动追加」 | 21 | [v1.11.1.md](v1.11.1.md) |
| 1.11.0 | 2026-11-26 | 设置页改为二级菜单 | 20 | [v1.11.0.md](v1.11.0.md) |
| 1.10.0 | 2026-11-26 | 模型档案 + 思考显示 + 本机命令 | 19 | [v1.10.0.md](v1.10.0.md) |
| 1.9.0 | 2026-11-01 | 长期记忆 + 上下文压缩 | 18 | [v1.9.0.md](v1.9.0.md) |
| 1.8.0 | 2026-11-01 | 代码执行 + 提示词自动生成 | 17 | — |
| 1.7.0 | 2026-09-29 | 网页抓取 + HTTP 请求 + 回到底部 | 16 | — |
| 1.6.8 | 2026-09-27 | 任务列表与图片显示修正 | 15 | — |
| 1.6.7 | 2026-09-27 | 链接与图片收尾 | 14 | — |
| 1.6.6 | 2026-09-27 | 补全 Markdown 渲染 | 13 | — |
| 1.6.5 | 2026-09-19 | 修文件后缀被吞 | 12 | — |
| 1.6.4 | 2026-09-19 | 修工作区换不掉 | 11 | — |
| 1.6.3 | — | 修界面被挤出屏幕 | 10 | — |
| 1.6.2 | — | 修底栏与键盘之间的空白 | 9 | — |
| 1.6.1 | — | 修输入法遮挡 | 8 | — |
| 1.6.0 | — | 联网搜索 | 7 | — |
| 1.5.0 | — | 技能 + 自动化 | 6 | — |
| 1.4.0 | — | 支持发送图片和代码文件 | 5 | — |
| 1.3.0 | — | 本地对话存储 | 4 | — |
| 1.2.0 | — | Markdown 渲染 | 3 | — |
| 1.1.0 | — | 文件操作扩展 | 2 | — |
| 1.0.0 | — | 首个可用版本 | 1 | — |

「正文」一列是 `—` 的版本只有 CHANGELOG 条目，没有单独的 Release 文案。1.6.4 之前没有 git 记录，所以日期缺失 —— 不是漏填。

---

## 发一个新版本

### 1. 改版本号

`app/build.gradle.kts`：

```kotlin
versionCode = 31          // 只增不减
versionName = "2.3.3"
```

### 2. 编译并核对

出的是 **release 包**。前提是项目根目录有 `keystore.properties` 和 `phoclaw-release.jks`
（两者都在 `.gitignore` 里，不进仓库）：

```bash
./gradlew :app:assembleRelease --offline -x lintVitalRelease
aapt2 dump badging app/build/outputs/apk/release/app-release.apk | head -2
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk | head -8
```

必须同时确认三件事，缺一件就停下：

1. `versionCode='31' versionName='2.3.3'`
2. `package: name='com.phoclaw.chat'` —— **结尾不能带 `.debug`**
3. 签名 DN 是 `CN=PhoClaw, OU=Android, O=HDCJCI, ...`，不是 `CN=Android Debug`

第 3 条最容易出事：`assembleRelease` 在找不到 `keystore.properties` 时**不会报错**，
只会静默产出一个未签名的包，装上去会直接失败。

> `-x lintVitalRelease` 是因为离线环境跑不了 lint 的依赖分析。有网络时可以去掉，
> 让它跑一遍。

### 3. 改名并算校验值

```bash
cp app/build/outputs/apk/release/app-release.apk ../PhoClaw-v2.3.3.apk
md5sum    ../PhoClaw-v2.3.3.apk
sha256sum ../PhoClaw-v2.3.3.apk
```

文件名里不带 `-debug`，带 `-debug` 的只有历史上的旧包。

### 4. 写正文

新建 `docs/releases/v2.3.3.md`，结构照 `v2.3.0.md`：

> 一句话摘要 → 亮点（讲清**为什么这么设计**）→ 修了什么 → 安装说明 → 已知限制 → 校验值

### 5. 更新本文件

改两处：顶部的「当前版本」表格、下面的「版本索引」第一行。

### 6. 打 tag 并建 Release

```bash
git tag -a v2.3.3 -m "v2.3.3"
git push origin main --tags
```

然后建 Release：

```bash
tail -n +3 docs/releases/v2.3.3.md > /tmp/notes.md   # 跳过标题与元信息行
gh release create v2.3.3 --title "v2.3.3" --notes-file /tmp/notes.md \
  --latest ../PhoClaw-v2.3.3.apk
```

**标题只写版本号**，不写「— 主题」之类的副文案。版本主题在正文第一段讲，
标题栏只承担「这是哪一版」这一个作用，加了描述反而让列表读起来更乱。

### 7. 同步 `CHANGELOG.md`

加一节，按新增 / 修复 / 变更分类。Release 正文写「为什么」，CHANGELOG 写「改了什么」，两者不要互相复制。

### 8. 同步站点上的安装包

Release 建完只解决了一半 —— 从 `openclaw-free.de5.net` 下载的那份还是旧的。
这一步曾经漏掉过两个多月，用户从官网下的版本一直停在 1.6.5。

```bash
cd ../phoclaw-worker
cp ../PhoClaw-v2.3.3.apk public/app.apk
# 改 public/version.json 里的 version / label / notes
CLOUDFLARE_API_TOKEN=xxx CLOUDFLARE_ACCOUNT_ID=xxx wrangler deploy
```

部署后用 API 核对一次脚本的 `modified_on` 是不是刚才，别只看命令有没有报错。

---

## 版本号规则

`versionCode` 是 Android 判断「能不能覆盖安装」的唯一依据，**只增不减**；`versionName` 给人看，走语义化版本。

| 位置 | 什么时候动 |
|---|---|
| patch（2.0.**0** → 2.0.**1**） | 修 bug、小调整 |
| minor（2.**0**.0 → 2.**1**.0） | 新增能力，但老用法不变 |
| major（**2**.0.0 → **3**.0.0） | 破坏性变更（改了指令格式、删了功能） |

有一处历史例外：`1.6.8 → 1.7.0` 时 `versionName` **跳过了 1.6.9** 直接进 minor 位，因为那一轮引入了两个全新的联网能力。`versionCode` 是连续的（15 → 16），只是名字跳了。CHANGELOG 开头也记了这件事。

---

## 附件约定

| 项 | 约定 |
|---|---|
| 文件名 | `PhoClaw-v{版本}.apk`（2.2.0 起不带 `-debug`） |
| 签名 | **项目专属密钥**，RSA 4096 / SHA-384，有效期至 2054-04-30 |
| 上传位置 | Release 附件 + 自建 Worker 的 `public/app.apk`（配套更新 `public/version.json`） |

`version.json` 的格式：

```json
{
  "version": "2.3.3",
  "file": "app.apk",
  "label": "PhoClaw-v2.3.3.apk",
  "notes": "一句话说明"
}
```

App 内的版本检查读的就是它 —— 忘了改的话，用户会一直被告知「已是最新」。

---

## 关于校验值

Release 正文里写 MD5 和 SHA-256，是因为 APK 走的是 HTTP 下载，没有签名校验链能覆盖传输过程。装之前对一下：

```bash
# Linux / macOS
md5sum PhoClaw-v2.3.3.apk
shasum -a 256 PhoClaw-v2.3.3.apk

# Windows PowerShell
Get-FileHash PhoClaw-v2.3.3.apk -Algorithm SHA256
```

对不上就别装 —— 要么下载断了，要么中间被换了。
