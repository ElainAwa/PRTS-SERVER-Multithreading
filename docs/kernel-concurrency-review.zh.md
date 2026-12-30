# PRTS 多线程内核审查与修复路线

[第二轮调度、跨岛依赖与缓存复测](kernel-round2.zh.md)

基线为 `base/new-kernel` 的 `037745f`，目标为 Minecraft 1.21.1、NeoForge、JDK 21。采用调用链审查、可复现的小型并发测试和基准对照。范围覆盖下述模块的关键路径，未逐个验证第三方模组。

## 一次 tick 的执行路径

- `bootstrap` 和 `installer` 负责启动和安装，`buildSrc` 处理映射和构建，`arclight-neoforge` 与 `arclight-fabric` 承接平台，`i18n-config` 提供配置资源。共享内核位于 `arclight-common/src/main/java/io/izzel/arclight/common/prts`。
- `PrtsMixinPlugin`、`fixes` 和 `config` 把事件、网络、区块、实体与存档接入内核。`KernelModule` 和 `SharedRuntime` 持有运行期资源。`DispatchPass.DispatchSettings` 结合 `OwnerScale` 解析池宽和队列容量。完整实体并行模式自动上限为 24，显式配置可到 32。保留自动策略及默认关闭的开关。
- `WorkerPool` 通过共享 inbox、worker 本地双端队列和传统作业队列派发。已接纳的排队及运行任务合用容量。主线程通常在 `CooperativeWait` 服务主线程请求，嵌套 worker 可直接参与。分片结束前不能复用写缓冲，取消回调也要结清领取的份额。
- `NativeEntityPump`、`RegionEntityBatchRuntime` 和 `BlockEntityParallelRuntime` 生成快照并分类。原生路径通过 owner、arena、commit 管理写入。模组路径由 `ModTopologyWaveRuntime` 对拓扑键、区块足迹和进程互斥键分组。大岛可再拆为分片。`RegionTickDagRuntime` 组合静态依赖和本 tick 的实体、主线程、原版方块实体门。`FlatDagScheduler` 用压缩稀疏行图和原子入度就绪计数执行。
- `ModLaneCoordinator` 跨维度仲裁互斥键，`ModWaveScope` 限定可写区块并收集延迟效果。`ModEventAndPluginRouter` 将混合监听链交回主线程。保持事件次序、冲突边、取消语义与回退路径。
- `TickRandomBatchRuntime` 将采样与刷怪重叠，`TickParallelRuntime` 构建计划刻冲突图。`PlayerRegionParallelRuntime` 以玩家分组派发。`ChunkColdExecutor` 为生成、光照和后台写入限流，`SaveParallelRuntime` 维护保存水位与玩家串行队列。

## 修复顺序与验收

| 顺序 | 代码证据和风险 | 修改与验证 |
| --- | --- | --- |
| 1 | `FlatDagScheduler.Graph` 对每个唯一位置做两遍邻域散列查询。混合半径 2 的节点每遍最多探测 80 个邻居，串行建图推迟所有根节点启动 | 对紧凑分布使用带边界的连续索引，跨度过大保留散列，保留重复坐标分支、着色和边顺序。对比 GraphBench 的校验和、分配量、中位耗时和 p95 |
| 2 | `WorkerPool.parallelFor` 主线程最多派出 24 份，分片固定最多 48 份。实体分类和刷怪也把槽位截到 24。32 线程池中有 8 个线程无法参与这些大循环 | 随存活线程和最小粒度扩展大池，保留小池粒度、显式槽位限制与嵌套保留量。测试 32 个参与者、限额、嵌套调用、异常及恰好一次覆盖 |
| 3 | 单岛 `PreparedWave` 的 owner map 为空，联合波次的 claim board 看不到该岛。严格子分片把整个方形邻域都当作已授权，还可用相同父岛 ID 动态认领同一远程位置。实体 AABB 的多个种子只按首块建分片 | 联合图登记单岛所有权，子分片用矩形和父足迹共同验证，禁止越过分片范围动态认领。建图覆盖所有种子和 halo。验证跨岛、同岛、共享边界与多区块实体 |
| 4 | `ChunkColdExecutor.pump` 被拒绝后只处理一个任务即返回，积压可以失去最后一个驱动者。`drainPlayerIoLane` 任务抛错时未清除 scheduled，重登、同步存档与关服可能永久等待。`RegionSingleWriter` 跨文件共用普通计数器，锁只覆盖单文件 | 拒绝后持续驱动队列，按 UUID 清理失败并继续 FIFO，统计改为并发安全。模拟拒绝、失败、多个写者和等待者 |
| 5 | 缺少常规内核测试源集，现有 `tools/kernel-benchmark` 主要覆盖建图 | 增加独立入口并接入同一 Gradle 初始化脚本。JDK 21 下复测，再尝试完整 NeoForge 构建。记录未覆盖项 |

## 后续性能验证

1. 在同一份存档副本上固定种子、视距、玩家移动轨迹、JVM 和模组版本。分别跑稀疏探索、密集 Create 基地、跨维度玩家与存档高峰。预热 5 分钟，每档采样 10 分钟，重复三次。比较基线和改动版的 4、8、16、24、32 worker，记录实际 CPU 配额。
2. 对照 tick p50/p95/p99、工作线程忙时、GC 分配、队列拒绝、冲突回退和延迟事件数量。用 JFR 栈区分建图、等待主线程、末尾长任务和 I/O。若增加线程时吞吐持平，优先检查最长依赖路径及 `ModLaneCoordinator` 等待时间。
3. 进一步评估 `appendIslandConflictEdges` 的出口与入口笛卡尔积、`refreshOrderAndSnapshot` 的周期重建、快速队列持续繁忙时传统作业的等待时间。需先用实服数据确定收益。不要直接移除跨岛依赖、强制把混合监听链送往 worker 或提高冷任务配额。
4. 若出现重复 tick、漏事件、存档不一致或尾延迟持续恶化，退回基线并保留分析记录。单个模组可先通过拓扑规则固定在主线程。

## 实施记录

- `Graph.ChunkIndex` 在两个方向都留出最大搜索半径。仅当含边界的面积不超过节点数的 8 倍时用连续数组，其他分布走散列。零半径仍检测重复坐标。无 lane 回调的图一次发布初始根，派发时用一次成功的 CAS 预留一批 drainer。带 lane 回调的图仍逐个提交，以允许同步回调解锁后继。
- 通用动态分片的目标数量改为 `max(48, 2 × 可用宽度)`，仍受调用方最小粒度、槽位、实时池宽和队列容量限制。分类、捕获、原生写集提取和刷怪的临时数组随工作量与池宽分配。原先固定在 8 个槽位的方块实体扫描也改为随负载扩展。增量匹配与缓存重建按快照下标收集结果，避免一个线程领取多段不连续区间时打乱同组 ticker 的顺序。
- 三处联合波次都从 `PreparedWave.ownerIslandOf` 查询所有权，保留共享哨兵与第二组偏移。子分片共享只读父足迹，用矩形做范围检查，省去逐分片创建集合的开销。严格分片越界会记录并拒绝本次写入，普通岛仍可认领空闲区块。后续建图把自适应记录和多种子 halo 纳入矩形。若跨度超过 16 个种子区块加两侧 halo，或串行尾部有额外学习区块，则该岛保持整体调度。异常路径不会重放模组回调，已产生的第三方副作用无法自动回滚。
- 冷任务拒绝后沿用内联回退并继续检查积压。玩家存档按 UUID 保证只有一个消费者，单个任务异常会记录日志并继续排空，原有 completed 指标记录执行结束次数，不能用于判断持久化成功。不同区域文件仍可并发写入，统计使用原子计数。

## 本地验证

云端 Linux，CPU 配额 2 核，JDK 21.0.13，fastutil 8.5.12。Gradle 8.13 的 buildSrc 成功，配置 common 时 `https://hub.spigotmc.org/versions/4344.json` 返回 HTTP 403。为隔离外部依赖，用 javac 直接编译实际调度、区域 DAG、模组拓扑与存档类。测试环境以临时替身提供 Minecraft 类型、配置及没有实际执行的宿主接口，未提交替身。未在本地验证完整 common、Mixin 转换或加载模组后的服务端。

### 对照检查

| 检查 | 037745f | 改动版 |
| --- | --- | --- |
| 200 组邻域与全对比较，包括负坐标、离散坐标及重叠 | 通过 | 通过 |
| 100 个冷任务，首个接纳后持续拒绝 | 留下积压 | 全部按序完成 |
| 同一 UUID 中首个任务抛异常 | 消费者异常退出 | 后续执行，等待正常结束 |
| 8 个并发区域写者，各 1,000 次重复与过期写 | 此次通过，未稳定复现丢计数 | 通过 |
| 32 线程到达屏障，索引限额、嵌套、异常 | 屏障缺 8 个参与者，后续子项未执行 | 通过 |
| 200 次 512 个前驱汇入一个节点，含重复开门、有限队列 | 通过 | 通过 |
| 两个单岛波次与多所有者边界 | 可错误认领对方区块 | 拒绝 |
| 同父岛严格子分片 | 允许父足迹外的写入 | 拒绝 |
| 跨区块 AABB 与学习足迹 | 首个远端依赖缺失 | 两条依赖均存在 |

改动版两个检查入口各连续完成 10 轮。基线单岛测试使用旧调用点的构造器，其余使用相同断言。LaneGraphBench 的 5 种形状通过与两两比较结果的核对。测试中的模拟存档失败会产生一条预期的错误日志。

### 建图微基准

仓库的 GraphBench 每组 4,096 个区块，固定随机种子，堆 256 MiB，预热 40 轮后采样 61 轮。基线与改动版各启 3 个独立 JVM，运行顺序为旧、新、新、旧、旧、新。下表分别取 3 个 JVM 对应指标的中位数。每组有序根与边的校验和在两版一致。

| 输入 | 校验和 | 中位耗时 ms，旧 → 新 | p95 ms，旧 → 新 | 每次分配 B，旧 → 新 |
| --- | --- | --- | --- | --- |
| DENSE_FIXED | ae3dd2f99f340736 | 3.834 → 2.097 | 5.349 → 3.199 | 469324 → 291181 |
| DENSE_MIXED | 4fa797bfc76776d | 8.372 → 4.867 | 10.703 → 5.433 | 537824 → 361920 |
| SPARSE_MIXED | 5b0ede2f54a0ea6d | 6.582 → 1.981 | 7.635 → 2.855 | 333104 → 229776 |
| ZERO_RADIUS | f24aefc3c7ab2dc5 | 1.340 → 0.806 | 1.702 → 0.857 | 262344 → 82088 |

SPARSE_MIXED 横向间距为 5，仍可使用连续索引。更远的散列回退仅验证了正确性。云端调度噪声会影响时间，单个 JVM 的 p95 可能回退。以上数据只衡量建图，屏障只验证可同时参与的线程数。实服 TPS、MSPT 和多核吞吐仍需前述场景验证。

具备 Spigot 依赖的环境可在仓库根目录执行以下命令。

```bash
./gradlew :bootstrap:neoforgeJar
./gradlew -I tools/kernel-benchmark/bench.gradle \
  :arclight-common:checkKernelConcurrency :arclight-common:checkModShards \
  :arclight-common:benchChunkGraph :arclight-common:benchLaneGraph
```
