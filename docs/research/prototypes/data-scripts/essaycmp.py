import sys
def load(p):
    d={}
    for l in open(p,encoding='utf-8'):
        t=l.rstrip('\n').split('\t')
        if len(t)>=2:
            try: d[t[0]]=int(t[1])
            except: pass
    return d
a=load(sys.argv[1]); b=load(sys.argv[2])
print("essay",len(a),"canto",len(b),"common",len(a.keys()&b.keys()),"only_canto",len(b.keys()-a.keys()),"only_essay",len(a.keys()-b.keys()))
diff=sum(1 for k in a.keys()&b.keys() if a[k]!=b[k]); print("weight differs",diff)
oc=sorted(b.keys()-a.keys(),key=lambda k:-b[k]); print("top canto-only",[(k,b[k]) for k in oc[:40]])
for w in ["嘅","咗","啲","嘢","冇","佢","喺","唔","咁","嚟","你好","你好嗎","唔該","多謝","係","嗎","的","了","是"]:
    print(w,a.get(w),b.get(w))
import collections
L=collections.Counter(len(k) for k in a); print("essay len dist",sorted(L.items())[:8])
simp=sum(1 for k in a if any(c in k for c in "们这说时国会对过还发"))
print("essay entries containing simplified-only chars",simp)
