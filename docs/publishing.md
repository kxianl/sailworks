# 发布清单（CurseForge → MC百科）

最后更新：2026-11-28。发布流程按这个顺序走：**先 CurseForge 0.1.0，
审核通过拿到公开链接，再建 MC百科条目并挂 CurseForge 下载链接。**

本文件是操作清单，不是商店文案模板；文案可以直接从 `README.md` 和
`CHANGELOG.md` 压缩。

---

## 0. 发布前检查

### 0.1 构建与 jar

```powershell
cd E:\document\sailworks
.\scripts\dev-build.ps1 build
```

只上传：

```
build/libs/sailworks-0.1.0.jar
```

**不要**上传 `sailworks-0.1.0-sources.jar`。

发布 jar 必须满足：

- 包含 `META-INF/neoforge.mods.toml`、`META-INF/LICENSE`、
  `assets/sailworks/ponder/sail_rig.nbt`；
- **不包含** `com/simibubi/`、`dev/ryanhcode/`、`net/createmod/` 等上游类；
- 元数据展开正确：`sailworks 0.1.0`、Minecraft `[1.21.1]`、
  NeoForge `[4,)`、Create `[6.0.10,)`、Sable `[2.0.0,3.0.0)`、
  Simulated `[1.3.2,)`、Aeronautics 可选 `[1.3.2,)`。

### 0.2 干净实例测试

只装这些依赖的实例里完整走一遍：

- NeoForge 21.1.247+
- Create 6.0.10
- Sable 2.0.4
- Simulated / Create: Aeronautics 1.3.2
- Sailworks 0.1.0

检查：

- 启动无缺依赖/崩溃；
- 放控制器、桅杆顶点、支点，用帆索链接器绑定；
- 收帆、张帆、推力、护目镜；
- 五页思索（搭帆、收放、布面与厚度、染料与旗帜、链接器）；
- 客户端配置项可读可改；
- 专用服务器能加载（至少启动一次）。

### 0.3 素材

| 用途 | 文件 | 尺寸 |
| --- | --- | --- |
| 项目图标 / 缩略图 | `art/sailworks_icon_512.png` | 512×512，蓝图网格方图（不透明） |
| Mods 列表 `logoFile` | `art/sailworks_icon_256.png` | 256×256 |
| 项目横幅 / 封面 | `art/sailworks_cover_1280x720.png` | 1280×720 |
| 画廊 | 游戏内 F2 截图 | 1920×1080 或原始分辨率 |

图标的风格是**蓝图图纸**：深蓝网格纸底、制图边框、四边刻度，一个物件居中，
不放文字（项目名由商店页面显示）。网格是主角，所以三个尺寸各自原生绘制，不要
把 1024 缩成 512/256 交付。图标不透明，上传前确认没有残留的透明外圈。
**不要**把 Create 官方 logo 放进项目图标/主图。图标由 `scripts/gen_thumbnail.py`
生成，封面由 `scripts/gen_cover.py` 生成（封面复用同一张蓝图板）。

### 0.4 AI 使用披露

本项目的实际开发方式：**玩法设计、数值、验收由人类完成；代码在 AI 辅助下
实现，并经几何自检、构建与游戏内实测。** 如果 CurseForge 表单有 AI 相关选项，
按实际选择；没有就在描述里加一句：

> Development note: gameplay design, balance and acceptance were human-directed;
> the code was written with AI assistance and verified with the project's geometry
> checks, builds and in-game testing.

中文版给 MC百科：

> 开发说明：玩法设计、数值与验收由人类完成；代码在 AI 辅助下实现，并经几何
> 自检、构建与游戏内实测。

不要写“纯手工”，也不要隐瞒。

### 0.5 上游边界与许可

- 本项目是 **MIT**，许可证随 jar 分发（`META-INF/LICENSE`）。
- Sable 使用 PolyForm Shield：Sailworks 是互补的附属，不重新分发 Sable，
  也不包含 Sable / Create / Aeronautics 的代码或素材。
- 项目图标/封面只使用本模组自己的贴图和自制字标；Create 官方 logo 不进入
  项目图标或 jar。
- 依赖关系在 CurseForge 上指向原项目，**不要**重新上传上游 jar。

---

## 1. GitHub 仓库（建议先做）

公开仓库能让 CurseForge 填源码/Issue Tracker，也保留“人类主导、持续测试”
的提交记录。

1. GitHub 网页 → **New repository** → 名称 `sailworks`；
   **不要**勾选自动生成 README/.gitignore。
2. 本地：

```powershell
cd E:\document\sailworks
git remote add origin https://github.com/kxianl/sailworks.git
git push -u origin main
git tag -a v0.1.0 -m "Sailworks 0.1.0"
git push origin v0.1.0
```

3. GitHub → Releases → Draft a new release → 选 `v0.1.0` →
   附上 `build/libs/sailworks-0.1.0.jar`。

仓库确认：

- `.gitignore` 已忽略 `build/`、`runs/`、`libs/`、第三方测试 jar；
- 仓库里没有 `sailworks_title.png`（那张完整标题图含 Create logo，只保留
  `art/title_sailworks_word.png` 的 SAILWORKS 部分）；
- `art/*.png` 已被 `.gitignore` 的例外保留，图标/封面会进仓库。

这三行已经写进 `neoforge.mods.toml`，`logoFile` 对应的 PNG 是
`src/main/resources/sailworks_logo.png`（由 `art/sailworks_icon_256.png` 复制而来）：

```toml
displayURL="https://github.com/kxianl/sailworks"
issueTrackerURL="https://github.com/kxianl/sailworks/issues"
logoFile="sailworks_logo.png"
```

元数据改动只影响 jar 内的 `neoforge.mods.toml`，需要重新构建一次。0.1.0 还没
上传 CurseForge，直接用这个构建即可；已经上传过的话发 0.1.1，不要替换已审核的
文件。

---

## 2. CurseForge

### 2.1 创建项目

1. 登录 CurseForge → **Author Dashboard → Start a Project**
   （或头像菜单里的创建项目）。
2. 选择 **Minecraft → Mods → NeoForge**。
3. 填写：
   - Name：`Sailworks`（或 `Sailworks — Sails for Create: Aeronautics`）；
   - Summary：`Multi-anchor, kinetically furled sails for Create: Aeronautics.`
   - Description：直接粘贴 `docs/store-description.md`（英文在前，中文在后）。
     该文件只用加粗和列表，CurseForge 与 MC百科的编辑器都能正确显示；改玩法
     数值时同步更新它，尤其是依赖版本、配置项和“说明”三条；
   - Avatar：`art/sailworks_icon_512.png`；
   - Banner：`art/sailworks_cover_1280x720.png`；
   - License：**MIT**；
   - Links：GitHub / Issue Tracker（如果有）；
   - Categories：Technology / Addons（选最接近的）。
4. **Relations（项目依赖）**：
   - Required：Create、Sable、Simulated；
   - Optional：Create: Aeronautics。
   - 用项目搜索添加；如果 Simulated/Aeronautics 在 CurseForge 上不是独立项目，
     在描述里写清“需要 Create: Aeronautics 1.3.2+（内含 Simulated）”并给链接。
     运行时的 `neoforge.mods.toml` 仍会强制检查这些 modId。

### 2.2 上传文件

- File：`build/libs/sailworks-0.1.0.jar`
- Display name：`Sailworks 0.1.0 — NeoForge 1.21.1`
- Release type：**Release**
- Game version：**1.21.1**
- Mod loader：**NeoForge**
- Environment：**Client and Server**
- Changelog：贴 `CHANGELOG.md` 的 0.1.0 内容
- File dependencies：同样挂 Required/Optional（和项目 Relations 是两套）

### 2.3 审核

- 先自动扫描，再人工审核；可能几小时到几天。
- 常见打回原因：缺依赖关系、描述不清、素材/代码来源、许可证、AI 披露不准确。
- 按审核消息修改；不要为了改元数据反复替换已通过的 0.1.0 文件，改动走 0.1.1。
- 通过后记下项目 URL 和文件 URL。

---

## 3. MC百科

MC百科是 wiki，不是下载站；条目通过后主要提供资料和**跳转到 CurseForge
下载**。

1. 登录 MC百科；新账号可能需要先获得编辑权限。
2. 搜索 `Sailworks` / `风帆工艺`，确认没有重复条目。
3. 创建 **模组** 条目，填写：
   - 中文名 / 英文名：`风帆工艺` / `Sailworks`（或英文名 + 中文别名）；
   - 作者、许可证（MIT）、支持版本（1.21.1）、加载器（NeoForge）；
   - 前置：Create、Sable、Simulated；可选：Create: Aeronautics；
   - 官方链接：**CurseForge 项目 URL**，有 GitHub 一起加；
   - 简介、特性、使用方法、配置、思索、已知限制：从 README 翻译/整理；
   - 截图/画廊：游戏内截图 + 项目图标/封面；
   - 分类/标签：科技、交通/运输、Create 附属、NeoForge 1.21.1。
4. 在“下载/收录”区域添加 **0.1.0**，下载地址填 **CurseForge 文件页**；
   如果有“收录 CurseForge 项目”的工具，优先用收录自动同步版本。
5. 提交审核，按编辑反馈修改。通过后把 MC百科链接补回 README/CurseForge 描述。

---

## 4. 发布顺序与回归

1. 本地构建 + 干净实例测试；
2. GitHub 推送 + Release（可选但推荐）；
3. CurseForge 创建项目、上传 0.1.0、等审核；
4. 审核通过后创建 MC百科条目、挂 CurseForge 链接、等审核；
5. 两边通过后，在 README 顶部加 CurseForge / MC百科 / GitHub 链接。

后续版本：

- 每次代码改动先跑 `scripts/geometry-check/run.ps1` 和 `scripts/dev-build.ps1 build`；
- 发新版本（0.1.1、0.2.0）而不是覆盖已审核文件；
- 更新 `CHANGELOG.md`，CurseForge 文件页贴对应段落；
- MC百科版本表同步新文件链接。

---

## 5. 发布前检查表

### A. 发布包

- 建什么：从干净工作树 `.\scripts\dev-build.ps1 build`。
- 看什么：`build/libs/sailworks-0.1.0.jar` 内容。
- 期望什么：有 LICENSE/neoforge.mods.toml/Ponder NBT，没有上游类；只上传这个 jar。

### B. 干净实例

- 建什么：只装 NeoForge/Create/Sable/Simulated/Aeronautics + Sailworks。
- 看什么：启动、模组列表、放帆/绑定/收放/推力/五页思索。
- 期望什么：无缺依赖、无崩溃、功能正常。

### C. CurseForge 页面

- 建什么：项目 + 0.1.0 文件 + 依赖关系。
- 看什么：审核状态、文件页的 Game Version/Loader/Dependencies。
- 期望什么：1.21.1 + NeoForge + Release；Required 三项、Optional 一项正确。

### D. MC百科条目

- 建什么：模组条目 + 0.1.0 版本 + CurseForge 下载链接。
- 看什么：审核反馈、版本表、前置模组。
- 期望什么：条目通过后能从 MC百科跳到 CurseForge；前置/版本与 jar 元数据一致。

---

## 6. 参考

- [Create: Blueprinted（缩略图渲染参考）](https://www.mcmod.cn/class/28628.html)
- [Mcreator 发布图规范](https://mcreator.net/wiki/modification-publishing-guidelines)
- [CurseForge 项目页](https://www.curseforge.com/minecraft)
- [MC百科模组区](https://www.mcmod.cn/modlist.html)
