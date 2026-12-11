# derive_quick.py rime_cangjie_dict [more dicts...] -> writes stats; quick = first+last for len>=3; skip z*
import sys, collections
CANTO = "嘅咗啲嘢冇佢喺唔咁嚟哋嗰乜嘥攰餸啱嚿揾搵冚噉嘞喇咩㗎囉吖啩嘛嘈喐嗮晒瞓攞諗睇咪俾畀𠵼𨋢𡃁㩒𢳂𠝹㷫嚡唞吓嬲屌閪撚柒"
out=None
args=sys.argv[1:]
if args and args[0].startswith('--out='): out=args.pop(0)[6:]
pairs=[]
for p in args:
    body=False
    for line in open(p,encoding='utf-8'):
        s=line.rstrip('\n')
        if s.strip()=='...': body=True; continue
        if not body or not s or s.startswith('#'): continue
        t=s.split('\t')
        if len(t)>=2 and len(t[0])==1: pairs.append((t[0],t[1]))
pref=collections.Counter(c[0] for _,c in pairs)
print("entries",len(pairs),"distinct chars",len({w for w,_ in pairs}),"x-prefixed",pref['x'],"z-prefixed",pref['z'])
q=collections.defaultdict(list)
for w,c in pairs:
    if c.startswith('z'): continue
    qc = c if len(c)<=2 else c[0]+c[-1]
    if w not in q[qc]: q[qc].append(w)
s=sorted(len(v) for v in q.values()); n=len(s)
print("quick codes",n,"avg",round(sum(s)/n,2),"median",s[n//2],"p90",s[int(.9*n)],"max",s[-1])
chars={w for v in q.values() for w in v}
print("canto missing",''.join(ch for ch in CANTO if ch not in chars) or 'none')
x=[(w,c) for w,c in pairs if c.startswith('x')][:15]; print("x samples",x)
ch2=collections.defaultdict(list)
for w,c in pairs: ch2[w].append(c)
print({k:ch2.get(k) for k in "你好嗎嘅咗啲嘢冇佢喺唔咁嚟㗎"})
if out:
    with open(out,'w',encoding='utf-8') as o:
        for k in sorted(q): o.write(k+','+','.join(q[k])+'\n')
