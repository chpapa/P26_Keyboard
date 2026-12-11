import sys,os,re,collections
d=sys.argv[1]; toks=[]; sents=0; mixed=0
for fn in os.listdir(d):
    t=open(os.path.join(d,fn),encoding='utf-8',errors='replace').read()
    for st in re.findall(r'<sent_tag>(.*?)</sent_tag>',t,re.S):
        w=[l.strip().split('/')[0] for l in st.strip().splitlines() if l.strip()]
        w=[x for x in w if x]; toks+=w; sents+=1
        if any(re.fullmatch(r'[A-Za-z]{2,}',x) for x in w): mixed+=1
lat=[x for x in toks if re.fullmatch(r"[A-Za-z']+",x)]
print("files",len(os.listdir(d)),"sents",sents,"tokens",len(toks),"chars",sum(len(x) for x in toks))
print("latin tokens",len(lat),"sentences with English word",mixed,f"({mixed/sents:.1%})")
print("top english",collections.Counter(x.lower() for x in lat).most_common(30))
