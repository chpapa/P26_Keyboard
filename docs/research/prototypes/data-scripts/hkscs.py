import json,sys,collections
S='/private/tmp/claude-501/s/157473459445/scratchpad/'
data=json.load(open(sys.argv[1],encoding='utf-8-sig'))
print("records",len(data)); vers=collections.Counter(d['hkscs-ver'] for d in data); print("by version",sorted(vers.items()))
cj=[d for d in data if d['cangjie']]; print("with cangjie",len(cj))
print("sample",[(d['char'],d['cangjie']) for d in cj[:5]])
uni={}
for l in open(S+'out_unihan_cj.tsv',encoding='utf-8'):
    c,v=l.rstrip('\n').split('\t'); uni[c]=v
same=sum(1 for d in cj if uni.get(d['char'])==d['cangjie'].lower()); have=sum(1 for d in cj if d['char'] in uni)
print("unihan has",have,"agree",same)
q=lambda c:c if len(c)<=2 else c[0]+c[-1]
qs=sum(1 for d in cj if d['char'] in uni and q(uni[d['char']])==q(d['cangjie'].lower())); print("quick agree",qs)
print("diff ex",[(d['char'],d['cangjie'],uni.get(d['char'])) for d in cj if d['char'] in uni and uni[d['char']]!=d['cangjie'].lower()][:15])
C="嘅咗啲嘢冇佢喺唔咁嚟哋嗰㗎"
m={d['char']:d['cangjie'] for d in data}; print({c:m.get(c) for c in C})
hk=set(open(S+'out_hkscs_chars.txt',encoding='utf-8').read()); chars={d['char'] for d in data}
print("HKSCS-2016 supplementary chars not in py big5hkscs codec:",len(chars-hk))
