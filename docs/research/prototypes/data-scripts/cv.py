import sys,re
CANTO="嘅咗啲嘢冇佢喺唔咁嚟"
for p in sys.argv[1:]:
    L=[l.strip() for l in open(p,encoding='utf-8') if l.strip()]
    chars=sum(len(l) for l in L); can=sum(1 for l in L if any(c in l for c in CANTO)); en=sum(1 for l in L if re.search(r'[A-Za-z]{2,}',l))
    print(p, "lines",len(L),"chars",chars,"lines w/ Cantonese markers",f"{can/len(L):.0%}","lines w/ Latin words",en)
