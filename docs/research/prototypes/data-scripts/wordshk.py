import csv,sys,collections
d=sys.argv[1]
def load(p):
    r={}
    with open(p,encoding='utf-8',newline='') as f:
        for row in csv.reader(f):
            if len(row)>=2 and row[0]!='Source':
                try: r[row[0]]=int(row[1])
                except: pass
    return r
cc=load(d+'/charcount.csv'); wc=load(d+'/existingwordcount.csv')
cj={k:v for k,v in cc.items() if len(k)==1 and ('㐀'<=k<='鿿' or ord(k)>=0x20000)}
tot=sum(cj.values())
print("charcount entries",len(cc),"CJK chars",len(cj),"CJK tokens",tot)
print("top30",''.join(sorted(cj,key=lambda k:-cj[k])[:40]))
print("words with counts",len(wc),"sum",sum(wc.values()))
print("top words",[w for w in sorted(wc,key=lambda k:-wc[k]) if len(w)>1][:40])
for w in ["你好","你好嗎","唔該","多謝","嘅","咗","係咪","冇問題"]: print(w,wc.get(w),cc.get(w))
L=collections.Counter(len(w) for w in wc); print(sorted(L.items())[:8])
