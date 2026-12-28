import sys
import numpy as np
from scipy.signal import butter,sosfilt
from scipy.io import wavfile
A='address' in sys.argv;X=2 if A else 0  # the film about the address search is two seconds longer from the app on
R=48000;D=26+X;N=R*D;M=np.zeros(N);F=np.zeros(N);r=np.random.default_rng(4)
def add(b,x,t,g=1):
    i=int(t*R);x=x[:max(0,N-i)];b[i:i+len(x)]+=x*g
T=lambda d:np.arange(int(d*R))/R
bp=lambda x,lo,hi:sosfilt(butter(2,[lo,hi],'band',fs=R,output='sos'),x)
f=lambda m:440*2**((m-69)/12)
def pluck(m,d=.5,b=1.):
    t=T(d);return sum(np.sin(2*np.pi*f(m)*k*t)*np.exp(-t*(5+3*k))/k**(1.6/b) for k in range(1,6))
def pad(ms,d):
    t=T(d);e=np.minimum(1,t/.25)*np.minimum(1,(d-t)/.25);return e*sum(np.sin(2*np.pi*f(m)*t+q)+.35*np.sin(4*np.pi*f(m)*1.002*t) for q,m in enumerate(ms))/len(ms)
def kick():t=T(.3);return np.sin(2*np.pi*(48*t+9*(1-np.exp(-t*30))))*np.exp(-t*12)
def hat():return bp(r.normal(size=int(.06*R)),6000,14000)*np.exp(-T(.06)*60)
def clap():return bp(r.normal(size=int(.2*R)),900,4000)*np.exp(-T(.2)*24)
def bass(m,d):t=T(d);return (np.sin(2*np.pi*f(m)*t)+.3*np.sin(4*np.pi*f(m)*t))*np.exp(-t*3)*np.minimum(1,t/.01)
B=60/112
# 1: easy drive home
for i,t in enumerate(np.arange(0,3.0,B/2)):add(M,pluck([69,72,76,79,76,72][i%6],.6),t,.16)
add(M,pad([57,60,64],3.2),0,.12)
# 2: stuck, a nagging low pulse that rises
add(M,pad([45,46,52],4.0),4.4,.16)
for i,t in enumerate(np.arange(4.4,8.1,B/2)):add(M,bass(33,.3),t,.24);add(M,hat(),t,.05+.012*i)
# 3: hit, silence, then the app: bright and moving
add(M,kick(),8.25,.9);add(M,bass(33,1.6),8.25,.5);add(M,clap(),8.55,.35)
prog=[([60,64,67],36),([67,71,74],43),([57,60,64],33),([65,69,72],41)];S=10.25;i=0
while S+i*B<24.6+X:
    t=S+i*B;c,b=prog[(i//4)%4]
    add(M,kick(),t,.5)
    if i%2:add(M,clap(),t,.16)
    add(M,hat(),t+B/2,.09);add(M,bass(b,.45),t,.3);add(M,bass(b,.3),t+B*.75,.16)
    if i%4==0:add(M,pad(c,4*B),t,.13)
    for k in range(2):add(M,pluck(c[(i*2+k)%3]+12*(1+((i+k)%4==3)),.45),t+k*B/2,.13)
    i+=1
for m in(60,64,67,72,76):add(M,pluck(m,1.5,1.3)*np.exp(-T(1.5)),24.5+X,.16)
# effects
t=T(D);v=np.interp(t,[0,3,4.25,10,10.3,18.4+X,18.7+X,21.9+X,22.2+X,26+X],[1,1,.35,.3,0,0,1,1,0,0]);ph=np.cumsum(38+34*v)/R
F+=(.10*np.sin(2*np.pi*ph)+.05*np.sin(4*np.pi*ph))*np.minimum(v*2,1)+bp(r.normal(size=N),150,900)*.05*np.where(v>.5,v,0)
q=T(1.0);add(F,bp(r.normal(size=len(q)),1800,4200)*np.exp(-((q-.45)/.25)**2)+.35*np.sin(2*np.pi*(2300*q-500*q*q))*np.exp(-((q-.6)/.18)**2),3.2,.16)
def horn(a,b,d):t=T(d);e=np.minimum(1,t/.02)*np.minimum(1,(d-t)/.04);return e*np.tanh(1.8*(np.sin(2*np.pi*a*t)+np.sin(2*np.pi*b*t)))
for a,b,d,at,gn in[(392,494,.22,4.9,.14),(392,494,.5,5.2,.15),(330,415,.7,5.9,.13),(440,554,.18,6.7,.12),(440,554,.18,6.95,.12),(349,440,.9,7.2,.14),(392,494,.3,7.7,.1)]:add(F,horn(a,b,d),at,gn)
cr=bp(r.normal(size=int(4.4*R)),300,1400);tt=T(4.4);cr*=(.55+.45*np.abs(np.sin(2*np.pi*1.05*tt)))*np.minimum(1,tt/.8)*np.minimum(1,(4.4-tt)/.4);add(F,cr,3.9,.11)
def whoosh(d=.55):t=T(d);return bp(r.normal(size=len(t)),500,5000)*np.sin(np.pi*t/d)**2
for at in((10.0,11.9,15.7,20.4,23.8) if A else (10.0,13.0,15.6,18.4,21.8)):add(F,whoosh(),at,.14)
for k,m in enumerate((88,95)):add(F,pluck(m,.7,1.4),10.95+k*.1,.22)
for at in((11.5,15.3,19.2) if A else (12.5,)):add(F,pluck(91,.2),at,.25)
if A:
    for i in range(8):add(F,bp(r.normal(size=int(.03*R)),2500,7000)*np.exp(-T(.03)*160),12.6+i*.15,.3)
    for k,m in enumerate((84,91)):add(F,pluck(m,.6,1.3),16.5+k*.12,.2)
x=M+F;x=np.tanh(x*1.25);x/=np.abs(x).max()/.89
rv=np.zeros(N)
for d,gn in((.031,.16),(.047,.12)):k=int(d*R);rv[k:]+=x[:-k]*gn
fade=np.interp(t,[0,.05,25.2+X,26+X],[0,1,1,0]);st=np.stack([x+rv,x+np.roll(rv,240)],1)*fade[:,None];st/=np.abs(st).max()/.89
wavfile.write('sound.wav',R,(st*32767).astype(np.int16))
