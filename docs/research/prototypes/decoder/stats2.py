import math,collections,random,sys
sys.path.insert(0,'/private/tmp/claude-501/s/157473459445/scratchpad/algo/src')
import decode as d
# 1. Chinese words whose Quick code string is also an English word
tot=0; hit=collections.Counter(); ex=collections.defaultdict(list)
for code,l in d.idx.items():
    for lp,w in l[:1]:
        n=d.words.get(w,0); tot+=n
        r=d.erank.get(code)
        if r is not None:
            for lim in (1000,5000,30000):
                if r<lim: hit[lim]+=n
            ex[len(code)].append((n,code,w,r))
print('freq mass of top-1 Chinese entries whose code is an English word: top1k %.3f top5k %.3f top30k %.3f'%tuple(hit[k]/tot for k in (1000,5000,30000)))
for L in sorted(ex)[:8]:
    print(L,len(ex[L]),[(c,w,r) for n,c,w,r in sorted(ex[L],reverse=True)[:14]])
# 2. English words as isolated token: compare score with best all-Chinese path
def zh_only(s):
    save=d.erank; d.erank={}
    r=d.decode(s); d.erank=save; return r
byl=collections.defaultdict(lambda:[0,0])
for i,w in enumerate(d.eng[:5000]):
    if not w.isalpha() or 'z' in w: continue
    z=zh_only(w)
    e=d.elogp(w)
    L=min(len(w),8)
    byl[L][0]+=1
    if z and z[0]>e: byl[L][1]+=1
print('top5k English words where best all-Chinese path outscores English unigram, by length (n, zh wins):',{k:tuple(v) for k,v in sorted(byl.items())})
# margin distribution for length>=4
m=[]
for w in d.eng[:5000]:
    if len(w)>=4 and w.isalpha() and 'z' not in w:
        z=zh_only(w); m.append((d.elogp(w)-z[0],w,d.show(z)))
m.sort(); print('smallest margins len>=4',m[:15]); print('median margin',m[len(m)//2][0])
# 3. held-out long phrases decoded from <=3-char words
random.seed(1)
long=[(w,n) for w,n in d.words.items() if 4<=len(w)<=8 and n>=50 and all(c in d.prim for c in w)]
random.shuffle(long); long=long[:1500]
import itertools
save={c:list(l) for c,l in d.idx.items()}
for c in d.idx: d.idx[c]=[(lp,w) for lp,w in d.idx[c] if len(w)<=3]
d.erank_save=d.erank; d.erank={}
s1=cc=ct=0
for w,n in long:
    r=d.decode(d.enc(w)); o=d.show(r) if r else ''
    s1+= o==w; ct+=len(w); cc+= sum(a==b for a,b in zip(o,w)) if len(o)==len(w) else 0
print('held-out phrases (4-8 chars, decoded with <=3-char word unigram only): sentence top1 %.3f char acc %.3f n=%d'%(s1/len(long),cc/ct,len(long)))
# char-unigram-only baseline with known segmentation
for c in d.idx: d.idx[c]=[(lp,w) for lp,w in d.idx[c] if len(w)<=1]
s1=cc=0
for w,n in long:
    r=d.decode(d.enc(w)); o=d.show(r) if r else ''
    s1+= o==w; cc+= sum(a==b for a,b in zip(o,w)) if len(o)==len(w) else 0
print('char-unigram baseline: top1 %.3f char acc %.3f'%(s1/len(long),cc/ct))
