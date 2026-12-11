import sys,re
sys.path.insert(0,'/private/tmp/claude-501/s/157473459445/scratchpad/algo/src')
import decode as d
cases=[
("{你好嗎}","你好嗎"),
("{你好嗎} hello!","你好嗎 Hello!"),
("hello {你好嗎}","Hello 你好嗎"),
("{我今日好忙}","我今日好忙"),
("{聽日}meeting{改期}","聽日 meeting 改期"),
("{我用}iphone","我用 iPhone"),
("ok","OK / 做"),
("{好}ok","好 OK"),
("on","on vs 倒/今"),
("i","I vs 戈"),
("a","a vs 日"),
("{我}","我 (的 same code)"),
("{我的}","我的"),
("{你食咗飯未}","你食咗飯未"),
("{多謝你}","多謝你"),
("{我哋一齊去睇戲}","我哋一齊去睇戲"),
("{聽日得唔得閒食飯}","聽日得唔得閒食飯"),
("{銅鑼灣地鐵站等}","銅鑼灣地鐵站等"),
("{請}call{我}","請 call 我"),
("whatsapp{我}","WhatsApp 我"),
("{我}book{咗枱}","我 book 咗枱"),
("{今晚}7{點見}","今晚7點見"),
("{買}3{部}iphone 16","買3部 iPhone 16"),
("hire","hire (zh path 我嚟)"),
("chat","chat (zh path 分開)"),
("{聽日}","聽日 (code = spa)"),
("{日本}","日本 (code = adm)"),
("{人生}","人生 (code = ohm)"),
("{一早}","一早 (code = maj)"),
("{佢話}ok{啦}","佢話 OK 啦"),
("{我喺}mtr{等你}","我喺 MTR 等你"),
("{好}hea","好 hea"),
("{香港}","香港"),
("{香}","香 (partial: prefix of 香港)"),
]
def enc(t): return re.sub(r'\{(.*?)\}',lambda m:d.enc(m.group(1)),t)
for t,exp in cases:
    s=enc(t)
    runs=re.findall(r'[a-z]+',s)
    outs=[]
    for r in runs:
        res=d.decode(r); outs.append(d.show(res))
    print('| `%s` | `%s` | %s | %s |'%(t,s,exp,' · '.join(outs)))
