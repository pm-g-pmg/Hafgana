// The film about the address search: the same drive, then "Where are you driving?" typed letter by letter on real screens.
DUR=28;
Object.assign(SWAP,{'בדרך הביתה…':'בדרך לפגישה עם חברים…','שוב הפגנה. שוב תקועים.':'הכביש חסום.\nשוב מאחרים.','נמאס לכם':'היה אפשר','מזה?':'לדעת.','לדעת לפני שיוצאים':'חיפוש לפי כתובת מדויקת','בקרוב ב-Google Play':'חפשו ב-Google Play'});
Object.assign(T,EN?{'בדרך לפגישה עם חברים…':'Off to meet friends…','הכביש חסום.\nשוב מאחרים.':'Road blocked.\nLate again.','היה אפשר':'You could have','לדעת.':'known.','חיפוש לפי כתובת מדויקת':'Search by exact address','חפשו ב-Google Play':'Find it on Google Play',
 'חדש ברדאר הפגנות\nמחפשים כתובת מדויקת':'New in Hafgana Radar\nsearch for an exact address','רחוב ומספר בית\nבעברית או באנגלית':'Street and number\nin English or Hebrew','יש הפגנה בדרך?\nרואים לפני שיוצאים':'A protest on the way?\nSee it before you leave','לחיצה אחת\nו-Waze נפתחת עם היעד':'One tap\nand Waze opens with your address','חדש בגרסה 2.4':'New in version 2.4'}:{});
const TYPED=EN?8:6,ASK=EN?[877,1027]:[827,977],PICK=[354,522],WAZE=[2388,2550];
function tapAt(X,Y,k,box,t,at){const u=P(t,at,at+.5);if(u<=0||u>=1)return;const x=X+PW*.5,y=Y+(box[0]+box[1])/2*k;g.fillStyle=`rgba(13,86,96,${.45*(1-u)})`;g.beginPath();g.arc(x,y,24+90*u,0,7);g.fill();g.fillStyle=`rgba(255,255,255,${.95*(1-u)})`;g.beginPath();g.arc(x,y,24,0,7);g.fill();g.strokeStyle=`rgba(13,86,96,${.8*(1-u)})`;g.lineWidth=5;g.stroke()}
phone=function(t){const inn=out(P(t,.1,.85)),X=(W-PW)/2,Y=L(H+60,392,inn),k=PW/1200,z=1+.36*ez(P(t,2.0,2.7))*(1-ez(P(t,7.9,8.5)));
 g.save();g.translate(W/2,Y+Math.sin(t*1.6)*5);g.scale(z,z);g.translate(-W/2,-Y);g.shadowColor='rgba(0,0,0,.5)';g.shadowBlur=70;g.shadowOffsetY=30;rr(X-20,Y-20,PW+40,PH+40,84,'#0a0c10');g.shadowColor='transparent';g.strokeStyle='#39474c';g.lineWidth=4;g.stroke();g.save();rr(X,Y,PW,PH,64);g.clip();
 const im=(i,dx)=>g.drawImage(i,X+dx,Y,PW,PH),ring=(b,a,c)=>{if(a<=0)return;rr(X+b[0]*k,Y+b[1]*k,(b[2]-b[0])*k,(b[3]-b[1])*k,44*k);g.strokeStyle=`rgba(${c},${a})`;g.lineWidth=7;g.stroke()};
 const a=ez(P(t,1.85,2.25)),b=ez(P(t,5.7,6.1)),n=Math.max(0,Math.min(TYPED,Math.floor((t-2.6)/(1.2/TYPED))+1));
 if(a<1){im(I.home,0);ring([40,ASK[0]-8,1160,ASK[1]+8],P(t,.95,1.2)*(1-a),'60,87,196')}
 if(a>0&&b<1){const dx=DIR*PW*(1-a);im(I.typed[t<2.6?0:n],dx);const f=P(t,4.15,4.4);if(f>0){g.globalAlpha=f;im(I.found,dx);g.globalAlpha=1}ring([24,PICK[0]+4,1176,PICK[1]-2],P(t,4.8,5.0)*(1-b),'13,86,96')}
 if(b>0){im(I.way,DIR*PW*(1-b));ring([40,I.warn[0],1160,I.warn[1]],P(t,6.4,6.65)*(1-P(t,7.7,7.95)),'190,24,60');ring([40,WAZE[0]-8,1160,WAZE[1]+8],P(t,8.6,8.85),'123,227,207')}
 tapAt(X,Y,k,ASK,t,1.45);tapAt(X,Y,k,PICK,t,5.25);tapAt(X,Y,k,WAZE,t,9.2);g.restore();g.restore()};
app=function(t){radar(t);phone(t);head('חדש ברדאר הפגנות\nמחפשים כתובת מדויקת',t,.3,3.3);head('רחוב ומספר בית\nבעברית או באנגלית',t,3.35,5.85);head('יש הפגנה בדרך?\nרואים לפני שיוצאים',t,5.9,8.2);head('לחיצה אחת\nו-Waze נפתחת עם היעד',t,8.25,10.8)};
const end0=end;end=function(t){end0(t);const u=out(P(t,1.2,1.6));g.save();g.globalAlpha=u;text('חדש בגרסה 2.4',W/2,1500+(1-u)*40,54,'#7be3cf',500);g.restore()};
render=function(t){g.setTransform(1,0,0,1,0,0);g.globalAlpha=1;g.clearRect(0,0,W,H);
 const wipe=(at,fa,fb,ta,tb)=>{const u=ez(P(t,at-.25,at+.25));if(u<1)fa(ta);if(u>0){g.save();g.beginPath();g.arc(W/2,1010,u*1450,0,7);g.clip();fb(tb);g.restore()}};
 if(t<10)scene(t);else if(t<10.5)wipe(10.25,scene,app,t,t-10);else if(t<20.4)app(t-10);else if(t<20.9)wipe(20.65,app,clear,t-10,t-20.4);else if(t<23.8)clear(t-20.4);else if(t<24.3)wipe(24.05,clear,end,t-20.4,t-23.8);else end(t-23.8)};
const init0=init;init=async function(){await init0();const im=s=>new Promise((r,j)=>{const i=new Image;i.onload=()=>r(i);i.onerror=j;i.src=`trip_${EN?'en':'he'}_${s}.png`});I.home=await im('list');I.typed=await Promise.all([...Array(TYPED+1).keys()].map(im));I.found=await im('found');I.way=await im('way');I.warn=EN?[188,860]:[188,795]};
