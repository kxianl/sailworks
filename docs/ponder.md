# 思索（Ponder）场景制作与修改

这篇文档写给要改风帆工艺思索场景的人。目标是：知道场景由哪几块组成、改坐标或文案时
要同步改哪里、怎么在游戏里确认没有写错。API 用法都是按 Ponder 1.0.82 的公开
接口写的，没有读过 Sable / Simulated 的源码。

## 它是什么

Ponder 是 Create 自带的演示动画系统。一个“场景”由三部分组成：

1. **结构示意图**（`.nbt`）：在固定的小空间里摆好的方块，Ponder 把它还原成一个
   只用于渲染的 `PonderLevel`；
2. **脚本**（`PonderStoryBoard`）：按时间轴执行的一条条指令——显示区块、转视角、
   弹出文字、高亮方块、画出“拿着某物品右键”的鼠标提示；
3. **文案**：`lang/*.json` 里的 `sailworks.ponder.*` 键。

场景不跑服务端 tick，也不改玩家存档。它只演示“对方块做什么、会看到什么”，
不执行真实玩法逻辑（比如帆索链接器不会真的把方块绑上）。

## 文件清单

| 作用 | 路径 |
| --- | --- |
| 场景脚本（三个 storyboard） | `src/main/java/dev/sailworks/client/ponder/SailworksPonderScenes.java` |
| 场景与索引标签注册 | `src/main/java/dev/sailworks/client/ponder/SailworksPonderPlugin.java` |
| 客户端注册入口 | `src/main/java/dev/sailworks/client/ClientSetup.java` 的 `registerPonder()` |
| 结构示意图 | `src/main/resources/assets/sailworks/ponder/sail_rig.nbt` |
| 示意图生成脚本 | `scripts/gen_ponder_schematic.py` |
| 中英文文案 | `assets/sailworks/lang/en_us.json`、`zh_cn.json` |

注册时机：`Sailworks` 的构造器只在物理客户端调用 `ClientSetup.registerPonder()`。
Ponder 在模组加载完成时把所有登记的 storyboard 编译成场景，因此这里必须早于
那一刻；不要在 `FMLClientSetupEvent` 之后才注册。

## 五个场景

| 场景 id | 挂在哪个物品下 | 内容 |
| --- | --- | --- |
| `sail_rig` | 风帆控制器 | 控制器、桅杆顶点、风帆支点分别是什么 |
| `sail_furl` | 风帆控制器 | 收帆与张帆动画、推力方向、应力计法 |
| `sail_cloth` | 风帆控制器 | 调整界面、布料与厚度及效果 |
| `sail_dye` | 风帆控制器 | 染色、旗帜印花与花纹对齐 |
| `sail_binding` | 帆索链接器 | 选支点、选两个桅杆、提交的三步 |

同一个物品可以挂多个场景（控制器的四页）。它们共用同一张示意图
`sail_rig`，靠 `scene.title(...)` 里的 id 区分，文案也按这个 id 取。

## 坐标

示意图是结构局部坐标，原点是结构最小角，不是世界坐标。布局常量在生成脚本和
场景代码里各写了一份，**改一边必须改另一边**：

| 方块 | 坐标 |
| --- | --- |
| 风帆控制器（朝南） | `(2, 1, 2)` |
| 桅杆顶点 | `(0, 7, 1)`、`(4, 7, 1)` |
| 风帆支点 | `(0, 3, 1)`、`(4, 3, 1)` |
| 输入传动轴（仅收放页） | `(2, 1, 3)`、`(2, 1, 4)`，`create:shaft`，轴沿 `z` |
| 结构尺寸 | `5 × 9 × 5` |
| 船甲板（布景） | `y = 0` 的 `5 × 5` 橡木木板；桅杆在船尾 `z = 0` 的中间 |

船尾桅杆的主结构是**云杉木板**，不是模组方块：

- 竖杆 `(2, 1..8, 0)`，比上横杆高出一格；
- 上横杆 `y = 7`、中横杆 `y = 3`，都在 `z = 0`，中间在 `x = 2` 处让给竖杆。

四个绑定点（两个桅杆顶点、两个支点）放在桅杆**朝控制器的那一侧、外移一格**
的 `z = 1` 上，即 `(0,7,1)`、`(4,7,1)`、`(0,3,1)`、`(4,3,1)`。所以帆面在
`z = 1` 的平面上，控制器在 `z = 2` 朝南（`south` 是 `+z`）：帆在桅杆前方、
控制器在帆前方，推力朝船头（`+z`）。控制器方块实体在 NBT 里已经预绑好了这
四个坐标，场景里不用再“绑一遍”就能看到完整的帆。

**帆布会忽略所有 `sail_mast` / `sail_anchor` 方块**（`solidQuery` 把它们当作
帆架的一部分），所以绑定点不会把帆面顶出平面。桅杆本身是普通木板，位于帆面
后方一格，不参与帆面绕行。

## 动态演示（搭帆页、收放页与布面页）

- **搭帆页分两段**：先显示船、桅杆和四个绑定点（`Selection.substract(controller)`），
  此时帆布不出现；最后再显示控制器，帆布随控制器一起出现。文案顺序也相应变成
  “桅杆顶点 → 支点 → 控制器 → 绑定”，`sail_rig.text_1..3` 的值已按这个顺序调整。
- **收放页只在帆实际移动时显示传动轴**：每次移动用
  `showIndependentSection(..., Direction.SOUTH)` 滑入两根 `create:shaft`，用
  `new CreateSceneBuilder(scene).world().setKineticSpeed(...)` 设定转速；移动结束
  立即 `setKineticSpeed(..., 0)` + `hideIndependentSection(...)`。第一次是
  **快收**（`+64`，20 tick 从 1 收到 0），第二次是**慢张**（`-16`，80 tick 从
  0 张到 1），所以方向和速度的差别都能直接看出来。其他页不显示这两根轴。
- **布面页（`sail_cloth`）只讲布料和厚度**，节奏是“说明 → 停顿 → 指向帆面显示
  当前值 → 停顿 → 修改并显示新值 → 停顿”。布料从 1.0（100％）改到 1.8（180％），
  厚度从 0.025 改到 0.08；分别用 `setPreviewCloth` / `setPreviewThickness`。
  显示值用全角 `％`（U+FF05），因为 Ponder 的文本路径会把 ASCII `%` 当格式符。
- **染料与旗帜页（`sail_dye`）**：右键红染料后帆变红；蓝旗帜先给一个白色十字，
  再用 `BannerPatterns.BORDER` 换成白色边框，配 `sail_dye.text_3` 说明花纹按
  帆面轮廓映射（上边随帆桁、两侧随帆边）。
- 视角：所有场景统一 `rotateCameraY(-90)`、`scaleSceneView(0.6)`；方向反了改
  `VIEW_YAW` 的符号，觉得太远/太近改 `VIEW_SCALE`。

甲板只是**静态布景**。Ponder 渲染的是一个虚拟静态世界，没有服务端、没有物理
模拟，装不下 Sable 的物理体；所以场景里不可能真的有一艘会浮会动的小船。加甲板
只是让帆看起来挂在一条船上，便于理解桅杆、帆桁和帆面的几何关系。如果要改船的
形状，改生成脚本里的 `DECK_SIZE` / `deck_blocks()`，不要去碰 Sable 的代码。

## 轮廓点数：支点与桅杆合计三个即可

帆面轮廓是**支点 + 桅杆顶点**的凸包，`SailGeometry.fit` 数的是这两者的总点数，
不是支点数。所以：

- 三个支点：合法；
- 两个桅杆顶点 + 一个支点：合法（三角形帆）；
- 一个桅杆顶点 + 两个支点：合法；
- 只有两个点、或三个点共线：没有面积，帆不存在。

护目镜的判定和文案都按“合计点数”来，改动这块逻辑时别退回只数支点。

改布局的流程：

1. 改 `scripts/gen_ponder_schematic.py` 顶部的常量；
2. 运行 `python scripts/gen_ponder_schematic.py` 重新生成 `sail_rig.nbt`；
3. 同步改 `SailworksPonderScenes.java` 里引用这些坐标的地方；
4. `./scripts/dev-build.ps1 build`。

不要手改 NBT：它是二进制且不可审阅，脚本是唯一事实来源。结构格式是原版
`StructureTemplate`（`DataVersion` 3955 对应 1.21.1），Ponder 按
`assets/<命名空间>/ponder/<路径>.nbt` 读取。

## 加一个场景

1. 在 `SailworksPonderScenes` 里加一个静态方法，签名是
   `(SceneBuilder scene, SceneBuildingUtil util)`；
2. 在 `SailworksPonderPlugin.registerScenes` 里登记：
   ```java
   helper.addStoryBoard(CONTROLLER, SailworksPonderScenes.SCHEMATIC,
           SailworksPonderScenes::myScene);
   ```
   `CONTROLLER` / `LINK` 就是要挂载的物品 id；
3. 在两份 lang 文件里加 `sailworks.ponder.<场景id>.header` 和
   `sailworks.ponder.<场景id>.text_1`、`text_2`……
4. 重启客户端。

**文案键由调用顺序决定**：场景里第 n 次 `showText(...)` 自动登记成 `text_n`。
所以增删或调换 `showText` 的顺序，必须同步改语言文件里的编号。

## 常用指令速查

| 想要的效果 | 写法 |
| --- | --- |
| 设场景 id 和英文标题 | `scene.title("id", "English title")` |
| 底板大小 | `scene.configureBasePlate(0, 0, 9)`、`scene.showBasePlate()` |
| 停顿 n tick | `scene.idle(20)`（20 tick = 1 秒） |
| 显示一整块区域 | `scene.world().showSection(util.select().everywhere(), Direction.DOWN)` |
| 显示指定范围 | `util.select().fromTo(x1, y1, z1, x2, y2, z2)` |
| 显示单个方块 | `util.select().position(x, y, z)` |
| 文字气泡 | `scene.overlay().showText(90).text("...").colored(PonderPalette.GREEN).pointAt(util.vector().centerOf(x, y, z)).placeNearTarget()` |
| 高亮一批方块 | `scene.overlay().showOutline(PonderPalette.BLUE, new Object(), selection, 70)` |
| “拿着某物品右键”提示 | `scene.overlay().showControls(pos, Pointing.UP, 70).withItem(new ItemStack(item)).rightClick()` |
| 滚轮提示 | `scene.overlay().showCenteredScrollInput(util.grid().at(x, y, z), Direction.UP, 70)` |
| 改场景里的方块实体 | `scene.world().modifyBlockEntity(util.grid().at(x, y, z), MyBlockEntity.class, be -> ...)` |
| 结束 | `scene.markAsFinished()` |

## 风帆工艺特有的三个坑

1. **布面是方块实体渲染器画的，不是方块本身。** 控制器所在的区块一显示，整张
   帆就会画出来。所以「搭一面帆」场景一次性显示整个结构，再用高亮分步讲解；
   如果按区块逐块显示，会出现“帆先挂在空中、桅杆后滑进来”的怪画面。
2. **Ponder 没有服务端 tick。** 客户端的张起度由一个平滑插值器驱动，正常靠服务端
   同步推进；Ponder 里它一直停在 0，帆会卷着。所以场景里调用
   `setPreviewUnfurl(1.0f)` 把它钉在满张状态。
3. **场景不能真的执行物品逻辑。** 链接器场景只演示“拿什么、点哪里、按哪键”，
   按钮不会真的改数据。文案要写成“右键会发生什么”，不要假装已经发生。

## 调试

- 进游戏，手持风帆控制器或帆索链接器，按默认 `W`（按键设置里可改）打开思索；
  也可以在思索索引里找「风帆」标签。
- 看不到场景：检查 `logs/latest.log`。示意图路径或格式错误、场景脚本抛异常都会
  在加载完成时打出来，搜索 `Ponder`、`schematic`、`ERROR`。
- 文字空白或串位：多半是 lang 键的 `text_n` 编号和 `showText` 顺序对不上。
- 改完场景必须重启客户端——场景在加载完成时编译，热重载不会重跑 storyboard。
