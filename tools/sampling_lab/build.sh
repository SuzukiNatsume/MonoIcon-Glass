#!/bin/bash
set -eu
lab=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$lab/../.." && pwd)
dst=$(mktemp -d "${TMPDIR:-/tmp}/suka-lab.XXXXXXXX")
echo "$dst"
cd "$root"
cp -R app/src "$dst/src"
mkdir "$dst/app"
mv "$dst/src" "$dst/app/"
cp -R gradle gradlew gradle.properties settings.gradle.kts build.gradle.kts "$dst/"
cp -R app/build.gradle.kts app/keepRules "$dst/app/"
cd "$dst"
dir=app/src/main/java/io/github/suzukinatsume/monoiconglass/theme/render
cp "$lab/SamplingLab.kt" "$dir/"
python3 - "$dir/Sampling.kt" <<'PY'
from pathlib import Path
import sys
p=Path(sys.argv[1])
s=p.read_text()
for name,args,ret in [('fit','source: GlassMask, side: Int','GlassMask'),('half','pixels: IntArray, w: Int, h: Int','IntArray')]:
 sig='fun '+name+'('+args+'): '+ret
 assert s.count(sig)==1
 params=', '.join(x.split(':')[0] for x in args.split(', '))
 s=s.replace(sig,sig+' =\n        SamplingLab.'+name+'('+params+') ?: '+name+'Reference('+params+')\n\n    '+sig.replace(name,name+'Reference'))
p.write_text(s)
PY
jni=app/src/main/jniLibs/arm64-v8a
mkdir -p "$jni"
{ echo 'const char* shader=R"glsl('; cat "$lab/kernel.glsl"; echo ')glsl";'; } >shader.h
"$ANDROID_HOME"/ndk/28.2.13676358/toolchains/llvm/prebuilt/*/bin/aarch64-linux-android35-clang++ \
  -O3 -shared -fPIC -I. "$lab/bridge.cpp" -o "$jni/libsamplinglab.so" \
  -lGLESv3 -lEGL -llog -static-libstdc++ -Wl,-z,max-page-size=16384
bash gradlew :app:assembleRelease
