import sys
exec(open('/tmp/rpw/draw5.py').read().split('# ---------------- build ----------------')[0])
from PIL import Image
T='/tmp/rpw/tex5/'
L=lambda n:Image.open(T+n+'.png').convert('RGBA')
S=3; Wb=264; Hb=236
cv=Image.new('RGBA',(Wb,Hb),(58,48,40,255)); ox=(Wb-256)//2
def put(im,x,ytop): cv.alpha_composite(im,(int(x),int(ytop)))
WHITE=(255,255,255,255)
y=4; t=L('title'); put(t,(Wb-t.width)//2,y); y+=t.height+4
put(L('header'),ox,y); hy=y+2
draw_text(cv,ox+16-text_w('N')//2,hy+3,'N',WHITE)
put(L('icon_person'),ox+34,hy+3); draw_text(cv,ox+45,hy+3,'игрок',WHITE)
vw=text_w('баланс'); put(L('icon_coin'),ox+248-vw-10,hy+3); draw_text(cv,ox+248-vw,hy+3,'баланс',WHITE)
y+=15
names=['liza_','Kyn','elochkagod','Fell__o_o','govnoldi','Evgench4ik','RePurMask','_IIERS_','AlexApper','Grostick_']
vals=['330 017 683','77 526 392','54 218 886','49 694 198','43 461 086','38 023 733','37 699 459','29 659 047','25 221 369','22 658 702']
def row(y,k,p,n,v):
    put(L(k),ox,y); draw_text(cv,ox+16-text_w(p)//2,y+3,p,WHITE)
    cv.paste((140,100,70,255),(ox+34,y+3,ox+42,y+11)); draw_text(cv,ox+46,y+3,n,WHITE)
    draw_text(cv,ox+238-text_w(v),y+3,v,WHITE); put(L('icon_coin'),ox+240,y+3)
for i in range(10):
    row(y,'row_'+('gsb'[i] if i<3 else 'n'),str(i+1),names[i],vals[i]); y+=13
row(y,'personal','661','waterhashh','0'); y+=15+6
bs=[L('btn_rich_s'),L('btn_time_n'),L('btn_kills_n')]; tot=sum(b.width for b in bs)+2*5
x=(Wb-tot)//2
for b in bs: put(b,x,y); x+=b.width+5
y+=15+5
f=L('footer'); put(f,(Wb-f.width)//2,y); s='Обновление через 53 сек'; tw=text_w(s)+10; fx=(Wb-tw)//2
put(L('icon_refresh'),fx,y+4); draw_text(cv,fx+10,y+4,s,(240,240,240,255))
print('total h',y+15,'buttons',tot)
cv.resize((Wb*S,Hb*S),Image.NEAREST).save('/tmp/rpw/preview5.png')
