# usage: analyze.py FORMAT FILE [label]
# FORMAT: cin | rime | ibus  ; outputs stats for code->char table
import sys, collections, unicodedata
fmt, path = sys.argv[1], sys.argv[2]
CANTO = "嘅咗啲嘢冇佢喺唔咁嚟哋嗰乜嘥攰餸啱嚿揾搵冚噉嘞喇咩㗎囉吖啩嘛嘈喐嗮晒瞓攞諗睇咪俾畀𠵼𨋢𡃁㩒𢳂𠝹㷫嚡唞吓嬲屌閪撚柒"
CANTO10 = "嘅咗啲嘢冇佢喺唔咁嚟"
def is_cjk(ch):
    o=ord(ch)
    return (0x3400<=o<=0x9FFF) or (0xF900<=o<=0xFAFF) or (0x20000<=o<=0x3FFFF) or (0x2E80<=o<=0x2FDF)
pairs=[]
with open(path,encoding='utf-8',errors='replace') as f:
    if fmt=='cin':
        on=False
        for line in f:
            s=line.rstrip('\n')
            if s.startswith('%chardef begin'): on=True; continue
            if s.startswith('%chardef end'): on=False; continue
            if on and s and not s.startswith('#'):
                p=s.split(None,1)
                if len(p)==2: pairs.append((p[0].strip(),p[1].strip()))
    elif fmt=='rime':
        body=False
        for line in f:
            s=line.rstrip('\n')
            if s.strip()=='...': body=True; continue
            if not body or not s or s.startswith('#'): continue
            p=s.split('\t')
            if len(p)>=2: pairs.append((p[1].strip(),p[0].strip()))
    elif fmt=='ibus':
        on=False
        for line in f:
            s=line.rstrip('\n')
            if s.startswith('BEGIN_TABLE'): on=True; continue
            if s.startswith('END_TABLE'): on=False; continue
            if on and s and not s.startswith('#'):
                p=s.split('\t')
                if len(p)>=2: pairs.append((p[0].strip(),p[1].strip()))
single=[(c,w) for c,w in pairs if len(w)==1 and is_cjk(w)]
multi=[(c,w) for c,w in pairs if len(w)>1 and all(is_cjk(x) for x in w)]
chars=set(w for _,w in single)
bycode=collections.defaultdict(list)
for c,w in single:
    if w not in bycode[c]: bycode[c].append(w)
sizes=[len(v) for v in bycode.values()]
lens=collections.Counter(len(c) for c,_ in single)
bmp=sum(1 for ch in chars if ord(ch)<0x10000)
print(f"file={path}")
print(f"entries={len(pairs)} single_cjk_entries={len(single)} distinct_chars={len(chars)} (BMP {bmp}, nonBMP {len(chars)-bmp}) multi_char_entries={len(multi)}")
print(f"code_len_dist={dict(sorted(lens.items()))}")
if sizes:
    s=sorted(sizes); n=len(s)
    print(f"codes={n} avg_chars_per_code={sum(s)/n:.2f} median={s[n//2]} p90={s[int(n*0.9)]} max={s[-1]} codes_with_>9={sum(1 for x in s if x>9)} unique_codes={sum(1 for x in s if x==1)}")
    top=sorted(bycode.items(),key=lambda kv:-len(kv[1]))[:5]
    print("top_collisions=", [(k,len(v),''.join(v[:12])) for k,v in top])
print("canto10_missing=", ''.join(ch for ch in CANTO10 if ch not in chars) or 'none')
print("canto_ext_missing=", ''.join(ch for ch in CANTO if ch not in chars) or 'none', f"({sum(ch in chars for ch in CANTO)}/{len(CANTO)})")
ch2codes=collections.defaultdict(list)
for c,w in single: ch2codes[w].append(c)
print("sample codes:", {k:ch2codes.get(k) for k in "你好嗎嘅咗啲嘢冇佢喺唔咁嚟日月"})
if len(sys.argv)>3:
    with open(sys.argv[3],'w',encoding='utf-8') as o:
        for w in sorted(chars): o.write(w+'\t'+' '.join(ch2codes[w])+'\n')
