import math, collections, pickle, time, sys
D='/private/tmp/claude-501/s/157473459445/scratchpad/algo/data/'
cj,char2codes,words,uni,eng=pickle.load(open(D+'model.pkl','rb'))
# file-order primary code
prim={}
for f in ['cangjie5.base.dict.yaml','quick5.supplement.dict.yaml']:
    body=False
    for l in open(D+f,encoding='utf-8'):
        l=l.rstrip('\n')
        if l=='...': body=True; continue
        if not body or not l or l.startswith('#'): continue
        p=l.split('\t')
        if len(p)<2 or len(p[0])!=1: continue
        c=p[1].replace("'","")
        if not c.isalpha() or c[0]=='z': continue
        prim.setdefault(p[0], c if len(c)<=2 else c[0]+c[-1])
def enc(s): return ''.join(prim[ch] for ch in s)
MAXW=6
# word index: code string -> [(logp, word)]
import itertools
total=sum(words.values())
idx=collections.defaultdict(list)
for w,n in words.items():
    if len(w)>MAXW or n<2 and len(w)>1: continue
    opts=[]
    ok=True
    for ch in w:
        if ch not in char2codes: ok=False;break
        opts.append(sorted(char2codes[ch]))
    if not ok: continue
    k=0
    for p in itertools.product(*opts):
        idx[''.join(p)].append((math.log(n/total),w)); k+=1
        if k>=8: break
for c in idx: idx[c].sort(reverse=True); idx[c]=idx[c][:12]
maxcode=max(len(c) for c in idx)
# fallback: every char in table w/o freq
FLOOR=math.log(0.5/total)
for q,cs in cj.items():
    have={w for _,w in idx.get(q,[])}
    if not have:
        idx[q]=[(FLOOR,c) for c in list(cs)[:3]]
erank={w:i for i,w in enumerate(eng)}
def elogp(w):
    r=erank.get(w.lower())
    if r is None: return None
    return math.log(0.08/(r+2.0))   # zipf-ish
def decode(s, sw=3.0, len_bonus=0.0, nbest=1, en_bias=0.0):
    """s: lowercase letters only. returns best path list of (start,end,text,kind)"""
    n=len(s); INF=1e18
    best=[(-INF,None)]*(n+1); best[0]=(0.0,None)
    # state includes last kind for switch penalty: 2 states
    dp=[{ } for _ in range(n+1)]; dp[0]={'B':(0.0,None)}
    for i in range(n):
        if not dp[i]: continue
        arcs=[]
        for L in range(1,min(maxcode,n-i)+1):
            for lp,w in idx.get(s[i:i+L],[])[:6]:
                arcs.append((i+L,lp,w,'Z'))
        for L in range(1,min(24,n-i)+1):
            lp=elogp(s[i:i+L])
            if lp is not None: arcs.append((i+L,lp+en_bias,s[i:i+L],'E'))
        for k,(sc,bp) in dp[i].items():
            for j,lp,w,kind in arcs:
                pen=sw if (k!='B' and k!=kind) else 0.0
                # E-E adjacency with no space is implausible
                if k=='E' and kind=='E': pen+=8.0
                v=sc+lp-pen
                if kind not in dp[j] or dp[j][kind][0]<v: dp[j][kind]=(v,(i,k,w,kind))
    if not dp[n]: return None
    k=max(dp[n],key=lambda x:dp[n][x][0]); sc=dp[n][k][0]
    out=[];i=n
    while i>0:
        _,(pi,pk,w,kind)=dp[i][k]; out.append((w,kind)); i,k=pi,pk
    return sc,out[::-1]
def show(r): return ''.join(w for w,_ in r[1]) if r else None
if __name__=='__main__':
    tests=[('你好嗎','你好嗎'),('我今日好忙','我今日好忙'),('聽日得唔得閒食飯','聽日得唔得閒食飯'),('香港天氣好熱','香港天氣好熱'),
    ('多謝你','多謝你'),('唔該晒','唔該晒'),('我哋一齊去睇戲','我哋一齊去睇戲'),('你食咗飯未','你食咗飯未'),('今晚開會','今晚開會'),
    ('我想問下幾時交','我想問下幾時交'),('佢話遲啲先到','佢話遲啲先到'),('請問洗手間喺邊度','請問洗手間喺邊度'),('明天早上九點見','明天早上九點見'),
    ('政府宣布新措施','政府宣布新措施'),('銅鑼灣地鐵站等','銅鑼灣地鐵站等'),('係咁先拜拜','係咁先拜拜'),('收到','收到'),('好','好'),('我','我'),('的','的')]
    tc=tok=s1=0
    for t,_ in tests:
        try: code=enc(t)
        except KeyError as e: print('no code',t,e); continue
        r=decode(code); o=show(r)
        ok=sum(a==b for a,b in zip(o,t)) if len(o)==len(t) else sum(1 for a in t if a in o)*0
        tc+=len(t); tok+=ok; s1+= o==t
        print(code,'->',o,'|',t,'OK' if o==t else 'XX', [w for w,_ in r[1]])
    print('sent top1 %d/%d char acc %.3f'%(s1,len(tests),tok/tc))
    print('--- english / mixed')
    for s in ['hello','ok','on','i','a','the','meeting','iphone','whatsapp','email','ofvdrfhello','hello'+enc('你好'),enc('我今日')+'ok'+enc('未'),enc('聽日')+'meeting'+enc('改期'),enc('我用')+'iphone',enc('好')+'ok',enc('開')+'party','in','to','so','no','me','we','do','go','is','it','at','be','up','hi','thanks','sorry','lunch','call'+enc('我')]:
        r=decode(s); print(s,'->',show(r),[ (w,k) for w,k in r[1]], '%.1f'%r[0])
    # timing
    long=enc('我哋一齊去睇戲聽日得唔得閒食飯香港天氣好熱')
    t=time.time(); 
    for _ in range(50): decode(long)
    print('len',len(long),'decode ms',(time.time()-t)/50*1000)
