import csv,collections,itertools
S='/private/tmp/claude-501/s/157473459445/scratchpad/'; D=S+'data/'
q=lambda c:c if len(c)<=2 else c[0]+c[-1]
cj={}
for l in open(S+'out_unihan_cj.tsv',encoding='utf-8'):
    c,v=l.rstrip('\n').split('\t'); cj[c]=q(v)
# fix known unihan error
cj['煲']='of'
def code(w):
    try: return ''.join(cj[c] for c in w)
    except KeyError: return None
# lexicon A: words.hk existingwordcount (PD, counts)
wc={}
with open(D+'wordshk/existingwordcount.csv',encoding='utf-8',newline='') as f:
    for r in csv.reader(f):
        if len(r)>=2 and r[0]!='Source':
            try: wc[r[0]]=int(r[1])
            except: pass
# lexicon B: essay-cantonese
ec={}
for l in open(D+'rime-cantonese/essay-cantonese.txt',encoding='utf-8'):
    t=l.rstrip('\n').split('\t')
    if len(t)>=2: ec[t[0]]=int(t[1])
for name,lex in [("words.hk counts",wc),("essay-cantonese",ec)]:
    lex={w:n for w,n in lex.items() if len(w)>=2 and code(w)}
    by=collections.defaultdict(list)
    for w,n in lex.items(): by[code(w)].append((n,w))
    tot=sum(lex.values()); top1=sum(max(v)[0] for v in by.values())
    amb=sum(1 for v in by.values() if len(v)>1)
    print(f"{name}: multi-char words {len(lex)}, distinct code strings {len(by)}, ambiguous codes {amb} ({amb/len(by):.1%}), token mass where word is top-1 for its code: {top1/tot:.1%}")
    for k in ['ofvdrf','ofvd','rmrf','yrrr','mrti']:
        print("  ",k,sorted(by.get(k,[]),reverse=True)[:6])
# single-char ambiguity for rf etc
inv=collections.defaultdict(list)
for c,k in cj.items(): inv[k].append(c)
print("ofvdrf per-char options:",len(inv['of']),len(inv['vd']),len(inv['rf']))
