import collections
S='/private/tmp/claude-501/s/157473459445/scratchpad/'; D=S+'data/'
def cin(p,lower=True):
    m=collections.defaultdict(set); on=False
    for l in open(p,encoding='utf-8'):
        s=l.rstrip('\n')
        if s.startswith('%chardef begin'): on=True; continue
        if s.startswith('%chardef end'): break
        if on and s and not s.startswith('#'):
            t=s.split(None,1)
            if len(t)==2 and len(t[1].strip())==1: m[t[1].strip()].add(t[0].lower())
    return m
def ibus(p):
    m=collections.defaultdict(set); on=False
    for l in open(p,encoding='utf-8'):
        if l.startswith('BEGIN_TABLE'): on=True; continue
        if l.startswith('END_TABLE'): break
        if on and not l.startswith('#'):
            t=l.rstrip('\n').split('\t')
            if len(t)>=2 and len(t[1])==1: m[t[1]].add(t[0])
    return m
def q(c): return c if len(c)<=2 else c[0]+c[-1]
uni={}
for l in open(S+'out_unihan_cj.tsv',encoding='utf-8'):
    c,v=l.rstrip('\n').split('\t'); uni[c]={q(v)}
hk=set(open(S+'out_hkscs_chars.txt',encoding='utf-8').read())
freq=collections.Counter()
for l in open(D+'rime-cantonese/essay-cantonese.txt',encoding='utf-8'):
    t=l.rstrip('\n').split('\t')
    if len(t)>=2 and len(t[0])==1: freq[t[0]]+=int(t[1])
top=[c for c,_ in freq.most_common() if c in hk]
T={'tw-cns simplecj':cin(D+'cin-tables/repo/simplecj.cin'),'ov simplex':cin(D+'openvanilla/DataTables/simplex.cin'),'ov simplex-ext':cin(D+'openvanilla/DataTables/simplex-ext.cin'),'ov qcj':cin(D+'openvanilla/DataTables/qcj.cin'),'ibus quick3':ibus(D+'ibus-mf/repo/tables/quick/quick3.txt'),'ibus quick5':ibus(D+'ibus-mf/repo/tables/quick/quick5.txt')}
for name,m in T.items():
    for N in (3000,len(top)):
        sub=top[:N]; n=sum(1 for c in sub if c in m); same=sum(1 for c in sub if c in m and m[c]&uni.get(c,set()))
        miss=[c for c in sub if c not in m]
        ex=[c+':'+'/'.join(sorted(uni.get(c,{'?'})))+'|'+'/'.join(sorted(m[c])) for c in sub if c in m and not m[c]&uni.get(c,set())][:12]
        print(f"{name:16} top{N}: present {n}/{N} agree-with-CJ3(Unihan) {same/n:.1%}  missing_examples={''.join(miss[:15])}")
    print("    diffs:",' '.join(ex))
    print("    HKSCS coverage:",len(hk&set(m)),"/",len(hk))
