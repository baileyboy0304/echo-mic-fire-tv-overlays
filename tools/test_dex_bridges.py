"""Check the actual shipped DEX: WebView discovers these methods by annotation."""
import io
import struct
import zipfile

def verify(package):
    with zipfile.ZipFile(package) as outer:
        with zipfile.ZipFile(io.BytesIO(outer.read('plugin.jar'))) as inner:
            dexes=[inner.read(n) for n in inner.namelist() if n.endswith('.dex')]
    found=set()
    for data in dexes:
        def u32(offset): return struct.unpack_from('<I',data,offset)[0]
        def leb(offset):
            value=shift=0
            while True:
                byte=data[offset];offset+=1;value|=(byte&127)<<shift
                if not byte&128:return value,offset
                shift+=7
        strings=[]
        for i in range(u32(56)):
            _,offset=leb(u32(u32(60)+4*i))
            strings.append(data[offset:data.index(0,offset)].decode('utf-8',errors='replace'))
        types=[strings[u32(u32(68)+4*i)] for i in range(u32(64))]
        for i in range(u32(96)):
            entry=u32(100)+32*i
            if types[u32(entry)]!='Lio/github/baileyboy0304/ksextras/EchoMicFireTvOverlays$DashboardBridge;':continue
            directory=u32(entry+20)
            assert directory,'DashboardBridge has no runtime annotations'
            offset=directory+16+8*u32(directory+4)
            for j in range(u32(directory+8)):
                method,annotations=struct.unpack_from('<II',data,offset+8*j)
                method_name=strings[u32(u32(92)+8*method+4)]
                for k in range(u32(annotations)):
                    annotation=u32(annotations+4+4*k)
                    annotation_type,_=leb(annotation+1)
                    if data[annotation]==1 and types[annotation_type]=='Landroid/webkit/JavascriptInterface;':found.add(method_name)
    assert {'ready','failed'}<=found,'Dashboard ready/failed WebView annotations were stripped'
    print('Shipped DEX retains runtime WebView readiness annotations')
