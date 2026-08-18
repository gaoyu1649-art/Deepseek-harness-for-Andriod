# -*- coding: utf-8 -*-
"""
dsh-offline v1.3.2 重打包：在现有资产（src 路径 dsh-offline.tar.zst，已含
v1.1.0/v1.2.0 全部补丁）上叠加以下新补丁（锚点严格校验，缺一即失败）：
  P11 (#2824-fix20) dsh-fs-local/lib/index.js  writeFileAtomic：createIfAbsent
                    no-replace 发布由 link() 硬链接改为"link 优先 + 探测目标
                    不存在时回退 rename"。根因：Android SELinux/LSM 或容器
                    安全策略禁止 link() 系统调用（EACCES/EPERM），write 工具
                    新建文件必然失败；同目录 rename 同样原子且不依赖 link。
                    edit 工具本就走 rename 路径（用户实测正常），此补丁让
                    write 与 edit 行为一致。
输出：_env/dsh-offline-v132.tar.zst（人工校验后覆盖 src 资产）
"""
import zstandard, tarfile, io

SRC = 'src_lite/app/src/main/assets/harness/offline/dsh-offline.tar.zst'
DST = '_env/dsh-offline-v132.tar.zst'
BASE = 'usr/local/node/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/'

PATCHES = [
    # P11 (#2824-fix20) dsh-fs-local：link 不可用（宿主机禁硬链接）时回退 rename
    (BASE + 'dsh-fs-local/lib/index.js',
     '\t\tif (createIfAbsent !== void 0) try {\n\t\t\tawait linkFile(tempPath, absolutePath);\n\t\t} catch (error) {\n\t\t\tawait throwGuardedCreateFailure(error, absolutePath, createIfAbsent.displayPath, inspectPublicationTarget);\n\t\t}',
     '\t\tif (createIfAbsent !== void 0) try {\n\t\t\tawait linkFile(tempPath, absolutePath);\n\t\t} catch (error) {\n\t\t\t// fix20：宿主机禁止 link()（EACCES/EPERM —— Android SELinux/LSM 或容器\n\t\t\t// 安全策略拦截硬链接创建）时，回退为"探测目标不存在 + 同目录 rename"，\n\t\t\t// 同样实现原子 no-replace 创建；目标已存在仍保持 FS_NOT_OBSERVED 语义。\n\t\t\tif (isPermissionError(error)) {\n\t\t\t\tlet existing;\n\t\t\t\ttry {\n\t\t\t\t\texisting = await inspectPublicationTarget(absolutePath);\n\t\t\t\t} catch (metadataError) {\n\t\t\t\t\tif (!isENOENT(metadataError) && !isENOTDIR(metadataError)) throw metadataError;\n\t\t\t\t}\n\t\t\t\tif (existing === void 0) {\n\t\t\t\t\tawait rename(tempPath, absolutePath);\n\t\t\t\t} else {\n\t\t\t\t\tawait throwGuardedCreateFailure(error, absolutePath, createIfAbsent.displayPath, inspectPublicationTarget);\n\t\t\t\t}\n\t\t\t} else {\n\t\t\t\tawait throwGuardedCreateFailure(error, absolutePath, createIfAbsent.displayPath, inspectPublicationTarget);\n\t\t\t}\n\t\t}',
     1),
]

def apply_patches(member_name, data):
    out = data
    for name, old, new, expect in PATCHES:
        if name != member_name:
            continue
        s = out.decode('utf-8')
        n = s.count(old)
        if n != expect:
            raise SystemExit(f'FATAL: anchor count mismatch in {name}: found {n}, expected {expect}\n  anchor: {old[:80]}...')
        s = s.replace(old, new, expect)
        out = s.encode('utf-8')
        print(f'  PATCHED {name} ({len(out)} bytes)')
    return out

patched_count = 0
total = 0
out_size = 0

with open(SRC, 'rb') as fin:
    dctx = zstandard.ZstdDecompressor()
    cctx = zstandard.ZstdCompressor(level=15)
    with open(DST, 'wb') as fout:
        with cctx.stream_writer(fout) as zwriter:
            with dctx.stream_reader(fin) as reader:
                with tarfile.open(fileobj=reader, mode='r|') as tf:
                    with tarfile.open(fileobj=zwriter, mode='w|') as tw:
                        for m in tf:
                            total += 1
                            if m.isreg():
                                data = tf.extractfile(m).read()
                                patched = apply_patches(m.name, data)
                                if patched is not data:
                                    patched_count += 1
                                out_size += len(patched)
                                ti = tarfile.TarInfo(name=m.name)
                                ti.size = len(patched)
                                ti.mode = m.mode
                                ti.mtime = m.mtime
                                ti.type = m.type
                                ti.uid = m.uid
                                ti.gid = m.gid
                                ti.uname = m.uname
                                ti.gname = m.gname
                                tw.addfile(ti, io.BytesIO(patched))
                            else:
                                tw.addfile(m)

print('total members:', total)
print('patched members:', patched_count)
print('output:', DST, f'({out_size:,} bytes decompressed)')
if patched_count == 0:
    raise SystemExit('FATAL: nothing was patched')
