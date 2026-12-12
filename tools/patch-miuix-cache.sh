#!/bin/bash
# 修复 Gradle 缓存中 miuix AAR 的 minCompileSdk（37→36）
python3 - <<'PY'
import zipfile, shutil, glob
paths = glob.glob('/opt/forgebuild/gradle-home/caches/modules-2/files-2.1/top.yukonga.miuix.kmp/**/*.aar', recursive=True)
fixed = 0
for p in paths:
    try:
        with zipfile.ZipFile(p, 'r') as z:
            target = 'META-INF/com/android/build/gradle/aar-metadata.properties'
            if target not in z.namelist(): continue
            data = z.read(target).decode()
            if 'minCompileSdk=37' not in data: continue
            new = data.replace('minCompileSdk=37', 'minCompileSdk=36')
            tmp = p + '.tmp'
            with zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as out:
                for n in z.namelist():
                    out.writestr(n, new if n == target else z.read(n))
        shutil.move(tmp, p)
        fixed += 1
    except Exception: pass
print(f"patched {fixed} AAR(s)")
PY
