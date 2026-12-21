# SukaIcon 采样实验

在仓库根目录执行 `bash tools/sampling_lab/build.sh`。脚本需要 ANDROID_HOME、项目所用 JDK、Android NDK 28.2.13676358 和 Python 3。第一行输出临时工程目录，未签名的 arm64 测试包位于该目录下的 `app/build/outputs/apk/release/`。使用与已安装版本相同的密钥签名才能覆盖安装。脚本只在临时副本中插入采样入口，普通构建不带实验代码。

## 真机运行

在安装测试包前执行 `adb shell setprop debug.suka.sampler 3` 选择模式。属性在进程初始化时读取，覆盖安装测试包会更新应用时间戳并使整套图标缓存失效。打开 SukaIcon，使用 Liquid Glass，保持前台直至生成完成。用 `adb logcat -s SamplingLab:I` 检查实际模式、失败与一致性记录。

| 数值 | 路径 |
| --- | --- |
| 0 | 原始 Kotlin |
| 1 | ARM64 NEON |
| 2 | OpenGL ES 3.1 Compute |
| 3 | NEON 与 Kotlin 双算，输出 Kotlin |
| 4 | GPU 与 Kotlin 双算，输出 Kotlin |

先用 3 和 4 验证两种尺寸的逐像素结果，再对 0、1、2 计时。若看到 kernel failed 或未出现预期模式，该轮不计入对应后端。结束后执行 `adb shell "setprop debug.suka.sampler ''"` 并装回常规 APK。

## 实验边界

- 仅替换 384 → 768 的双线性采样和 768 → 384 的透明度加权降采样。其他尺寸仍走 Kotlin。整数权重从 128 等比例约简到 4，边界复制和舍入保持一致。
- NEON 每次并行计算四个输出像素。JNI 临时固定数组，尚未针对长时间运行下的 GC 停顿做压力测试。
- GPU 通过专用线程持有一个 EGL 上下文，两个独立计算阶段前后均需同步 CPU 内存。实验资源随进程退出回收。正式集成前还需处理上下文丢失、线程退出、驱动兼容和资源回收。
- 计时取同一批 PNG 缓存最早与最晚修改时间之差，排除首张之前的初始化与末张之后的主题安装。像素比较以包名、尺寸和解码后 RGBA 字节的摘要为准。动态图标另行核对。

## Redmi Turbo 3 实测

SukaIcon 3.0.5 四线程版，Adreno 735，OpenGL ES 3.2。顺序为 Kotlin、NEON、GPU、GPU、NEON、Kotlin。每轮重建 137 张静态缓存，六轮均与四线程版基准逐像素一致。两条路径的双算验证分别记录到 143 次 fit 和 143 次 half，未出现差异。

| 采样后端 | 首轮（秒） | 次轮（秒） | 均值（秒） |
| --- | ---: | ---: | ---: |
| Kotlin | 6.032 | 6.884 | 6.458 |
| NEON | 6.184 | 6.328 | 6.256 |
| GLES | 6.144 | 6.084 | 6.114 |

样本量较小，Kotlin 两次相差 0.852 秒，超过各后端均值差。这个实验不足以证明某个后端稳定领先。若同时执行两个内核，每张图在 JVM 数组和 GL 映射缓冲区之间复制 11.25 MiB 数据。后续可先测量光栅化和 PNG 编码，再判断是否值得移植完整的像素流水线。
