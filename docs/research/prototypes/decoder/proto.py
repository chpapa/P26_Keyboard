import sys, math, collections, re
D='/private/tmp/claude-501/s/157473459445/scratchpad/algo/data/'
def rows(f):
    body=False
    for l in open(D+f,encoding='utf-8'):
        l=l.rstrip('\n')
        if l=='...': body=True; continue
        if not body or not l or l.startswith('#'): continue
        p=l.split('\t')
        if len(p)>=2: yield p[0],p[1]
cj=collections.defaultdict(set)
for f in ['cangjie5.base.dict.yaml','quick5.supplement.dict.yaml']:
    for t,c in rows(f):
        if len(t)!=1 and not (len(t)==2 and 0xD800<=ord(t[0])<=0xDBFF): continue
        c=c.replace("'","")
        if not c.isalpha() or c[0] in 'z' : continue
        if c[0]=='x' and len(c)>1: pass
        q=c if len(c)<=2 else c[0]+c[-1]
        cj[q].add(t)
# freqs
uni=collections.Counter(); words={}
for l in open(D+'essay-cantonese.txt',encoding='utf-8'):
    p=l.rstrip('\n').split('\t')
    if len(p)!=2: continue
    w,n=p[0],int(p[1])
    if n<=0: continue
    words[w]=n
    if len(w)==1: uni[w]+=n
allchars=set().union(*cj.values())
char2codes=collections.defaultdict(set)
for q,cs in cj.items():
    for c in cs: char2codes[c].add(q)
print('codes',len(cj),'chars',len(allchars), '1-letter codes',sum(1 for q in cj if len(q)==1),'2-letter',sum(1 for q in cj if len(q)==2))
sizes=sorted(len(v) for v in cj.values())
print('cands/code: median',sizes[len(sizes)//2],'mean',sum(sizes)/len(sizes),'max',sizes[-1])
# restrict to chars with freq>0 (common)
common={c for c in allchars if uni[c]>0}
cs2=sorted(len(v&common) for v in cj.values())
print('common chars',len(common),'cands/code common: median',cs2[len(cs2)//2],'mean',sum(cs2)/len(cs2),'max',cs2[-1])
# freq-weighted: when typing char c (by unigram freq), rank of c among its code's candidates sorted by freq; top1 acc
tot=0;top1=0;rk=collections.Counter();exp_cands=0
for c in common:
    f=uni[c]
    q=min(char2codes[c],key=len) if False else sorted(char2codes[c])[0]
    lst=sorted(cj[q]&common,key=lambda x:-uni[x])
    r=lst.index(c)
    tot+=f; rk[min(r,10)]+=f; exp_cands+=f*len(lst)
print('isolated-char unigram top1 %.3f top3 %.3f top6 %.3f top9 %.3f; expected #cands %.1f'%(rk[0]/tot,sum(rk[i] for i in range(3))/tot,sum(rk[i] for i in range(6))/tot,sum(rk[i] for i in range(9))/tot,exp_cands/tot))
# fraction of 26 and 676 codes valid
print('valid 1-letter',sorted(q for q in cj if len(q)==1))
two=[a+b for a in 'abcdefghijklmnopqrstuvwxyz' for b in 'abcdefghijklmnopqrstuvwxyz']
print('valid 2-letter codes',sum(1 for q in two if q in cj),'/676; with common char',sum(1 for q in two if cj.get(q,set())&common))
# English words segmentable as quick?
eng=[l.strip() for l in open('/Users/chpapa/Workspaces/P26_Keyboard/app/src/main/assets/EnglishWords.txt') if l.strip() and not l.startswith('#')]
valid={q for q in cj if cj[q]&common}
def nseg(s):
    n=len(s); ways=[0]*(n+1); ways[0]=1
    for i in range(n):
        if not ways[i]: continue
        for L in (1,2):
            if i+L<=n and s[i:i+L] in valid: ways[i+L]+=ways[i]
    return ways[n]
alpha=[w for w in eng if w.isalpha()]
seg=[w for w in alpha if nseg(w)>0]
print('english words',len(alpha),'segmentable as Quick',len(seg),'%.3f'%(len(seg)/len(alpha)),'top1000:',sum(1 for w in alpha[:1000] if nseg(w)>0))
print('not segmentable sample',[w for w in alpha if nseg(w)==0][:30])
# number of segmentations for length n ~ fibonacci
for s in ['ofvdrf','hello','ok','on','iphone','whatsapp']: print(s,'segmentations',nseg(s))
# words -> quick code strings; phrase collisions
import itertools
def codes_for(w):
    opts=[]
    for ch in w:
        if ch not in char2codes: return []
        opts.append(sorted(char2codes[ch]))
    if len(opts)>6: return []
    return [''.join(p) for p in itertools.product(*opts)][:8]
ph=collections.defaultdict(list)
for w,n in words.items():
    if 2<=len(w)<=6:
        for c in codes_for(w): ph[c].append((n,w))
print('phrases indexed',sum(len(v) for v in ph.values()),'distinct code strings',len(ph))
tot=top=0
for c,l in ph.items():
    l.sort(reverse=True); s=sum(n for n,_ in l); tot+=s; top+=l[0][0]
print('word-level (2-6 char words, exact code string) freq-weighted top1 %.3f'%(top/tot))
import pickle
pickle.dump((dict(cj),dict(char2codes),words,dict(uni),eng),open(D+'model.pkl','wb'))
