import zstandard, tarfile, io, sys, hashlib

SRC = 'src_lite/app/src/main/assets/harness/offline/dsh-offline.tar.zst'
DST = '_env/dsh-offline-patched.tar.zst'
TARGET = 'usr/local/node/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist/assets/index-Dqw48FrP.js'

OLD = 'await s.await(),this.assertEntriesActive()'
NEW = ('await new Promise((res,rej)=>{const t=setTimeout(()=>{'
       'console.error("[dsh-boot-diagnosis] boot await timed out after 20s, forcing assertEntriesActive");'
       'res()},20e3);s.await().then(()=>{clearTimeout(t);res()},'
       'e=>{clearTimeout(t);rej(e)})}),this.assertEntriesActive()')

patched = False
count = 0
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
                            count += 1
                            data = tf.extractfile(m).read() if m.isreg() else None
                            if m.name == TARGET and data is not None:
                                s = data.decode('utf-8')
                                if OLD not in s:
                                    raise SystemExit('ERROR: anchor not found in target file')
                                s = s.replace(OLD, NEW, 1)
                                data = s.encode('utf-8')
                                patched = True
                                print('PATCHED', m.name, '->', len(data), 'bytes')
                            if m.isreg():
                                out_size += len(data)
                                # 用原 TarInfo，但修正 size 为 data 长度
                                ti = tarfile.TarInfo(name=m.name)
                                ti.size = len(data)
                                ti.mode = m.mode
                                ti.mtime = m.mtime
                                ti.type = m.type
                                ti.uid = m.uid
                                ti.gid = m.gid
                                ti.uname = m.uname
                                ti.gname = m.gname
                                tw.addfile(ti, io.BytesIO(data))
                            else:
                                # 目录/符号链接/硬链接等，原样复制（不带 fileobj）
                                tw.addfile(m)

print('total members:', count)
print('patched:', patched)
print('output:', DST)
