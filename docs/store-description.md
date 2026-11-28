# 商店描述（CurseForge / MC百科）

用途：CurseForge 项目页的 **Description** 正文。英文在前、中文在后，中文部分
同时可以直接用作 MC百科的正文。

粘贴范围：从下面的 `SAILWORKS` 这一行开始，到中文最后一行结束。本文件开头的
说明不要粘进去。

排版约定：只用 `**加粗**` 和 `-` 列表，不用 `#` 标题——CurseForge 的编辑器对
Markdown 标题的渲染不稳定，MC百科的编辑器也不认。空行分段。

事实来源：`README.md` 的功能表和 `CHANGELOG.md`。改玩法数值时同步改这里，
尤其是依赖版本、配置项名称和“已知限制”三条。

---

SAILWORKS

Rigged, kinetically furled sails for Create: Aeronautics.

Build a mast out of any blocks, put a Sail Controller at its foot, two Mast Heads at
the ends of the yard, and Sail Anchors wherever the cloth should reach. Give the
controller rotation and the sail comes alive: it furls, spreads, bellows, catches
blocks on the way out, and pushes your ship through Sable's physics.

**The rig**

- **Sail Controller** — the only block with kinetic input. Both ends of its shaft
  accept power.
- **Mast Heads (2)** — define the yard and the furling axis.
- **Sail Anchors** — outline the cloth. The sail is the convex hull of every bound
  point, so three points already make a valid sail (two mast heads plus one anchor,
  or the other way round).
- **Sail Linker** — binds the points to a controller. When a point is rejected the
  action bar says why: not this controller's anchor, already bound, too far, over
  the area limit, or over the anchor limit.

**Furling**

The sign of the controller's rotation decides furl or spread (which sign does which
depends on the controller's facing), the magnitude sets the speed, and 0 RPM holds
the sail still. Furling rolls the cloth onto the yard from both sides.

**Thrust**

A spread sail pushes along its normal through Sable's PROPULSION force group, the
same way Create's own propulsion moves a sub-level. Stress scales with sail area and
speed. The thrust constant lives in the server config.

**Cloth and thickness**

Right-click the controller empty-handed to open the adjustment screen. Cloth sets how
far the sail bellows; the slider stays visible across its whole range even on large
sails. Thickness is the distance between the front and back faces, and it also sets
how fat the furled bundle gets. Both are per-sail, clamped on the server, and synced
back to the client.

Rigging, sag and shape follow the cloth: free edges bow out, gravity pulls them down,
and the cloth routes around solid blocks instead of clipping through them.

**Banners**

Right-click the controller with a banner to stamp its base colour and up to 16 pattern
layers onto the cloth. The banner is not consumed. Patterns follow every deformation —
billow, edge bow, block routing and furling.

**Goggles**

Engineer's Goggles show sail area, cloth, thickness, spread state and the current
thrust.

**Ponder**

Five in-game scenes cover it all: building the rig, furling and thrust, cloth and
thickness, dye and banners, and binding with the Sail Linker. No third-party editor
or addon is needed to read them.

**Decorative controller**

A second controller with no kinetic input, no furling, no stress and no thrust. It
stays fully spread, does not need mast heads, and is meant for harbours and set
dressing. Mast heads still decide which way the sail faces if you place them.

**Config**

- Client (`sailworks-client.toml`, or Mods → Sailworks → Config): facing arrows,
  texture repeat, edge-bow ratios, pattern offset.
- Server: maximum sail area, thrust per block of area, anchor count and distance
  limits.

Client settings are purely visual and never take part in area, thrust or stress
maths.

**Requirements**

- Minecraft 1.21.1, NeoForge
- Create 6.0.10+
- Sable 2.0.4+
- Create: Aeronautics (includes Simulated) 1.3.2+
- Install on both client and server.

**Notes**

- Sail geometry is drawn client-side, so many or very large sails cost GPU time. The
  renderer lowers mesh detail with distance and skips patterns beyond 64 blocks.
- If a physics bearing splits or cancels the sub-level, the controller clears its
  bindings; re-bind on the new body. This is deliberate: stale bindings used to keep
  producing thrust.
- MIT licensed. Sailworks does not bundle or redistribute Create, Sable or
  Aeronautics code or assets.

**Development note**

Gameplay design, balance and acceptance were human-directed; the code was written with
AI assistance and verified with the project's geometry checks, builds and in-game
testing.

---

SAILWORKS（风帆工艺）

为《机械动力：航空学》加入可收放的多支点风帆。

用任意方块搭一根桅杆，杆脚放风帆控制器，帆桁两端放两个桅杆顶点，再用风帆支点
圈出帆面。给控制器接上转动，帆就活了：会收、会张、会鼓、出帆时会绕开挡路的
方块，并靠 Sable 的物理把你的船推走。

**帆架**

- **风帆控制器**：唯一有动力输入的方块，转轴两端都能接。
- **桅杆顶点 ×2**：决定帆桁位置和收放轴。
- **风帆支点**：勾出帆面轮廓。帆面是所有这些点的凸包，所以三个点就能成帆
  （两个桅杆顶点加一个支点，或反过来）。
- **帆索链接器**：把点绑到控制器上。点被拒绝时动作栏会说明原因：不是这个控制器
  的支点、已绑定、距离太远、超过面积上限、超过支点数量上限。

**收放**

转速的符号决定收还是放（具体哪个符号对应哪个方向，跟控制器朝向有关），绝对值
决定快慢，0 转速就停在原地。收帆时布面向帆桁收拢，两侧有支点就一起收。

**推力**

张开的帆沿法线推，走 Sable 的 PROPULSION 力组，和 Create 自己的推进方式一致；
应力按帆面面积和转速缩放，推力系数在服务端配置里。

**布料与厚度**

空手右键控制器打开调整界面。布料决定帆鼓多深，滑块整段都有可见效果，大帆也
吃得住。厚度是帆面前后两面的距离，同时决定卷起来那捆有多粗。每面帆单独设置，
服务端夹紧后同步回客户端。

绕行、下垂和形状都跟着布料走：自由边会外鼓，重力会把帆脚往下拉，帆面会绕开
实心方块而不是穿进去。

**旗帜印花**

拿旗帜右键控制器，底色和最多 16 层图案会一起印到帆面上，旗帜不消耗。花纹会
跟着鼓包、帆边弯曲、绕行和收帆一起变形。

**护目镜**

工程师护目镜显示帆面积、布料、厚度、张开状态和当前推力。

**思索**

五页游戏内教程：搭帆架、收放与推力、布料与厚度、染料与旗帜、链接器绑定。
不需要任何第三方编辑器或前置模组就能看。

**装饰风帆控制器**

另一个版本：没有动力输入、不收放、不产生应力和推力，固定满张，适合港口和
布景。它不要求放桅杆顶点；如果你放了，顶点仍然决定帆的朝向。

**配置**

- 客户端（`sailworks-client.toml`，或 Mods → Sailworks → Config）：朝向箭头、
  贴图重复、帆边外鼓比例、花纹离布面距离。
- 服务端：最大帆面积、每格面积的推力、支点数量与距离上限。

客户端设置是纯视觉的，不参与任何面积、推力或应力计算。

**依赖**

- Minecraft 1.21.1 / NeoForge
- Create 6.0.10+
- Sable 2.0.4+
- Create: Aeronautics（内含 Simulated）1.3.2+
- 客户端和服务端都要装。

**说明**

- 帆面在客户端绘制，帆特别多或特别大时会吃显卡；渲染器会按距离降低网格精度，
  64 格外不再绘制印花。
- 物理轴承拆分或取消子物理体后，控制器会清空旧绑定，需要在新物理体上重新
  绑定。这是故意的：旧绑定曾会继续产生幽灵推力。
- MIT 许可。Sailworks 不打包、也不重新分发 Create / Sable / Aeronautics 的代码
  或素材。

**开发说明**

玩法设计、数值与验收由人类完成；代码在 AI 辅助下实现，并经几何自检、构建与
游戏内实测。
