import sys, collections
S='/private/tmp/claude-501/s/157473459445/scratchpad/'
D=S+'data/'
def q(c): c=c.lower(); return c if len(c)<=2 else c[0]+c[-1]
def ibus(p):
    m=collections.defaultdict(set); on=False
    for l in open(p,encoding='utf-8'):
        if l.startswith('BEGIN_TABLE'): on=True; continue
        if l.startswith('END_TABLE'): break
        if on and not l.startswith('#'):
            t=l.rstrip('\n').split('\t')
            if len(t)>=2 and len(t[1])==1: m[t[1]].add(t[0])
    return m
def rime(*ps):
    m=collections.defaultdict(set)
    for p in ps:
        b=False
        for l in open(p,encoding='utf-8'):
            s=l.rstrip('\n')
            if s=='...': b=True; continue
            if b and s and not s.startswith('#'):
                t=s.split('\t')
                if len(t)>=2 and len(t[0])==1: m[t[0]].add(t[1])
    return m
cj3=ibus(D+'ibus-mf/repo/tables/cangjie/cangjie3.txt')
cj5i=ibus(D+'ibus-mf/repo/tables/cangjie/cangjie5.txt')
cj5r=rime(D+'rime-cangjie/cangjie5.base.dict.yaml')
uni={}
for l in open(S+'out_unihan_cj.tsv',encoding='utf-8'):
    c,v=l.rstrip('\n').split('\t'); uni[c]={v}
hk=set(open(S+'out_hkscs_chars.txt',encoding='utf-8').read())
# freq from essay-cantonese single chars + essay
freq=collections.Counter()
for p in [D+'rime-cantonese/essay-cantonese.txt']:
    for l in open(p,encoding='utf-8'):
        t=l.rstrip('\n').split('\t')
        if len(t)>=2 and len(t[0])==1: freq[t[0]]+=int(t[1])
top=[c for c,_ in freq.most_common() if c in hk]
print("freq chars",len(freq),"in hkscs",len(top))
def agree(a,b,chars):
    n=same=0; ex=[]
    for c in chars:
        if c in a and c in b:
            n+=1
            if a[c]&b[c]: same+=1
            elif len(ex)<25: ex.append(c+':'+'/'.join(sorted(a[c]))+'|'+'/'.join(sorted(b[c])))
    return n,same,ex
T3000=top[:3000]
for name,a,b in [("unihan vs ibus-cj3",uni,cj3),("unihan vs ibus-cj5",uni,cj5i),("unihan vs rime-cj5",uni,cj5r),("ibus-cj3 vs rime-cj5",cj3,cj5r)]:
    n,s,ex=agree(a,b,T3000); print(f"FULL CJ {name}: top3000 overlap {n} same {s} ({s/n:.1%})")
def qmap(m): return {c:{q(x) for x in v if not x.lower().startswith(('x','z'))} or {q(x) for x in v} for c,v in m.items()}
Q3,Q5,QU=qmap(cj3),qmap(cj5r),qmap(uni)
for name,a,b in [("QUICK unihan vs cj3",QU,Q3),("QUICK unihan vs cj5(rime)",QU,Q5),("QUICK cj3 vs cj5(rime)",Q3,Q5)]:
    for N in (3000,len(top)):
        n,s,ex=agree(a,b,top[:N]); print(f"{name}: topN={N} overlap {n} same {s} ({s/n:.1%}) diff {n-s}")
    print("  examples:",' '.join(ex[:25]))
# collisions in HK set using unihan quick
bycode=collections.defaultdict(list)
for c in top:
    if c in QU:
        for k in QU[c]: bycode[k].append(c)
for N in (2000,4000,6000):
    sub=set(top[:N]); bc=collections.Counter()
    for c in sub:
        for k in QU.get(c,()): bc[k]+=1
    v=sorted(bc.values()); print(f"Unihan-derived quick, top{N} chars: codes {len(v)} avg {sum(v)/len(v):.1f} max {v[-1]} codes>9 {sum(x>9 for x in v)}; rank-1 hit rate (char is most frequent in its code): ", end='')
    best={}; 
    for c in top[:N]:
        for k in QU.get(c,()): best.setdefault(k,c)
    hit=sum(freq[c] for c in top[:N] if any(best.get(k)==c for k in QU.get(c,())))
    tot=sum(freq[c] for c in top[:N]); print(f"{hit/tot:.1%} of token mass; top-9 page: ", end='')
    rank={}
    for k,lst in bycode.items():
        for i,c in enumerate([x for x in lst if x in sub]): rank.setdefault(c,i)
    print(f"{sum(freq[c] for c in top[:N] if rank.get(c,99)<9)/tot:.1%}")
allq=collections.Counter()
for c in hk:
    for k in QU.get(c,()): allq[k]+=1
v=sorted(allq.values()); print("Unihan-derived quick over all HKSCS chars",len(hk),": codes",len(v),"avg",round(sum(v)/len(v),1),"max",v[-1])
with open(S+'out_quick_unihan_hk.csv','w',encoding='utf-8') as o:
    for k in sorted(bycode): o.write(k+','+','.join(bycode[k])+'\n')
