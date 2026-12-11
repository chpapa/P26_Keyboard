import sys, glob, collections, os
d=sys.argv[1]
cnt=collections.Counter(); cj={}; hsrc=set(); bigfive=set(); hkglyph=set(); canton={}
for p in glob.glob(os.path.join(d,'Unihan_*.txt')):
    for l in open(p,encoding='utf-8'):
        if l.startswith('#') or not l.strip(): continue
        u,k,v=l.rstrip('\n').split('\t',2)
        cnt[k]+=1
        ch=chr(int(u[2:],16))
        if k=='kCangjie': cj[ch]=v
        elif k=='kIRG_HSource': hsrc.add(ch)
        elif k=='kBigFive': bigfive.add(ch)
        elif k=='kHKGlyph': hkglyph.add(ch)
        elif k=='kCantonese': canton[ch]=v
for k in ['kCangjie','kIRG_HSource','kBigFive','kHKGlyph','kCantonese','kHKSCS','kTGH','kFrequency']:
    print(k,cnt.get(k,0))
print("fields with HK:",[k for k in cnt if 'HK' in k or 'Canton' in k])
CANTO="嘅咗啲嘢冇佢喺唔咁嚟哋嗰乜嘥攰餸啱嚿揾搵冚噉嘞喇咩㗎囉吖啩嘛嘈喐嗮晒瞓攞諗睇咪俾畀𠵼𨋢𡃁㩒𢳂𠝹㷫嚡唞吓嬲屌閪撚柒"
print("canto missing kCangjie:",''.join(c for c in CANTO if c not in cj))
print("HSource∩kCangjie",len(hsrc&cj.keys()),"HSource without kCangjie",len(hsrc-cj.keys()))
print({c:cj.get(c) for c in "你好嗎嘅咗啲嘢冇佢喺唔咁嚟㗎"})
# hkscs codec coverage
def enc(c):
    try: c.encode('big5hkscs'); return True
    except: return False
hk=[c for c in cj if enc(c)]
print("kCangjie chars encodable in big5hkscs:",len(hk))
allhk=set()
for o in list(range(0x3400,0xA000))+list(range(0xF900,0xFB00))+list(range(0x20000,0x2FA20)):
    c=chr(o)
    if enc(c): allhk.add(c)
print("big5hkscs CJK total",len(allhk),"of which w/o kCangjie",len(allhk-cj.keys()), "H-source total",len(hsrc), "Hsrc not in codec",len(hsrc-allhk))
open(sys.argv[2],'w',encoding='utf-8').write(''.join(sorted(allhk)))
with open(sys.argv[3],'w',encoding='utf-8') as o:
    for c,v in cj.items(): o.write(c+'\t'+v.lower()+'\n')
