package net.createtraincontrol.client.sound;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.GZIPInputStream;
import net.createtraincontrol.train.sound.VvvfSynth;

/**
 * Keikyu N1000 Siemens GTO, approved V23 strong preview (V22-B core).
 * Acoustic coordinate q is not a measured shaft or electrical frequency.
 * All waveform phases, filters and gain control are per Voice, not per buffer.
 * The calibration contains only scalar parameters, never recorded PCM.
 */
public final class SiemensGtoV23Audio {
    public static final double Q_PER_MPS = 2.27;
    private static final int RATE = VvvfSynth.SAMPLE_RATE;
    private static final int SINE_SIZE = 16384;
    private static final double[] SINE = new double[SINE_SIZE + 1];
    private static final double A3 = alpha(.003), A11 = alpha(.011), A25 = alpha(.025),
        A35 = alpha(.035), A85 = alpha(.085), A90 = alpha(.090), A15 = alpha(.015),
        A120 = alpha(.120), A80 = alpha(.080);
    private static final double[] NOTES = {175,196,223,233,262,295,311,350,400};
    private static final double[] NOTE_EDGES = {.068423592996,.691752427729,1.178540145985,1.460364963504,
        1.844671532847,2.228978102190,2.485182481752,2.946343907618,3.444478829747};
    private static final double[] PWM_NOTE_EDGES = {0,.4769839286,.8624571429,1.232260714,1.583260714,
        2.028278571,2.441957143,2.8211625,3.51};
    private static final int[][] PA = {{1,0},{1,-2},{1,2},{1,-4},{1,4},{1,-6},{1,6},{1,-8},
        {2,0},{2,-2},{2,2},{2,-4},{2,4},{2,-6},{2,6},{4,0},{6,0},{8,0},{8,-2},{8,2}};
    private static final int[][] BA = {{1,0},{1,-2},{1,-4},{1,-6},{1,-8},{2,0},{2,-2},{2,2},{2,-4},{2,4}};
    private static final int[][] REST = {{1,-8},{1,-6},{1,-4},{1,-2},{1,2},{1,4},{1,6},
        {2,-6},{2,-4},{2,-2},{2,2},{2,4},{2,6},{8,-2},{8,2}};
    private static final int[] PS = {3,4,6,7,8,9,10,11,12,13,14,15,16,18,21,24,26,27,28,30,
        34,35,36,38,45,46,48,50,58,60,62,63,66,68,70,72,74,75,84};
    private static final int[] BS = {3,4,6,7,8,9,10,11,12,13,14,15,16,18,20,21,24,27,28,30,
        32,35,36,42,44,45,46,48,50,58,60,72,74};
    private static final int[] MO = {2,4,6,8,10,14}, OLD_MO = {2,4,6,7,9,12,14,18,28,36};
    private static final double[] OLD_MA = {.004,.005,.009,.004,.004,.007,.006,.003,.004,.002};
    private static final double[] PE = {11.5,13.3,15.3,19.1,26.7}, BE = {11.2,13.1,14.9,21.2,26.2,28.8};
    private static final int[] PR = {36,30,24,18,0}, BR = {36,30,24,18,12,0};
    private static final int[] AO = {6,12,24,30,36,48,60,72,96,120,144};
    private static final double[][] AP = {
        {0,.010,.010,0,.039,0,0,.090,0,0,.010},
        {0,.012,.048,.020,0,0,.100,0,0,.014,0},
        {.009,.010,.105,0,0,.075,0,0,.012,0,0},
        {0,.023,.115,0,.073,.010,0,.014,0,0,0},
        {.007,.130,.022,0,.009,0,0,0,0,0,0}};
    private static final double[][] AB = {
        {0,.014,0,0,.040,0,0,.085,0,0,.013},
        {.012,0,.027,.024,0,0,.093,0,0,.012,0},
        {.019,.013,.065,0,0,.095,0,0,.016,0,0},
        {0,.023,.037,0,.090,0,0,.015,0,0,0},
        {.013,.037,.080,0,0,.028,0,0,0,0,0},
        {.008,.125,.015,0,.005,0,0,0,0,0,0}};
    private static final int[] PA_SHARED = indices(PA, false), BA_SHARED = indices(BA, false),
        PA_REST = indices(PA, true), BA_REST = indices(BA, true);
    private static final double[] MODE_HZ = {190,330,540,820,1250,1800,2600,3700},
        MODE_Q = {2.3,2.8,3.2,3.5,4,4,4.5,5},
        MODE_GAIN = {.22,.34,.38,.45,.34,.29,.21,.14};
    private static final Calibration CAL = Calibration.load();

    static {
        for (int i=0;i<=SINE_SIZE;i++) SINE[i]=Math.sin(2*Math.PI*i/SINE_SIZE);
    }

    private final double[] noteAmp = new double[12], sharedAmp = new double[12],
        restAmp = new double[REST.length], powerAmp = new double[PS.length], brakeAmp = new double[BS.length],
        anchorP = new double[AO.length], anchorB = new double[AO.length];
    private final double[] pa = new double[PA.length], ba = new double[BA.length], ps = new double[PS.length],
        bs = new double[BS.length], mp = new double[MO.length], mb = new double[MO.length];

    // Exact V22 filter topology and coefficients (SciPy butter(2, ...), fs=44100).
    private final Filter bodyForce = bp(.00745754943285,-1.75700414067,.787899851587,-1.97841898393,.978698158666);
    private final Filter bodyField = bp(.00155851113693,-1.89820845637,.904926651246,-1.98500591117,.985162651384);
    private final Filter midLine = bp(.0535939238023,-1.27030157742,.51931713546,-1.87815904847,.888146168451);
    private final Filter midForce = bp(.062131808895,-1.20107977856,.481494563007,-1.88525764722,.893634537194);
    private final Filter targetBand = bp(.00964703636984,-1.71993834287,.759847548607,-1.97639038306,.976720494121);
    private final Filter lowBand = bp(.00172187487524,-1.89474390667,.90238142089,-1.98173846813,.981987573349);
    private final Filter midBand = bp(.0153130692189,-1.66034711182,.753137518929,-1.89327516802,.905494825459);
    private final Filter highBand = bp(.0368449540946,-1.23822367384,.674956797861,-1.64496413625,.79382324609);
    private final Filter rmsBand = bp(.0804236589721,-1.05731269795,.382645766012,-1.97987421626,.980082859952);
    private final Filter lowpass = new Filter(new Biquad(.118148850749,.236297701499,.118148850749,-.820646519525,.293241922522));
    private final Filter highpass = new Filter(new Biquad(.997987115675,-1.99597423135,.997987115675,-1.99597017964,.995978283058));
    private final Biquad[] modes = new Biquad[MODE_HZ.length];
    private final Pwm pwm = new Pwm();
    private double q, phase, detunePlus, detuneMinus, detuneMotor, carrier;
    private double power, brake, brakeMix, motorGain, targetRms2, lowRms2, midRms2, highRms2;
    private double gain = 1, targetGain = 1, guard = 1, targetGuard = 1, ceiling = -16, measuredRms2;
    private double allowedDb = -32, brakeAge = 1;
    private int previousMode;
    private long samples;

    public SiemensGtoV23Audio() {
        for(int i=0;i<modes.length;i++) modes[i]=peak(MODE_HZ[i],MODE_Q[i]);
    }

    public double frequency() { return 2*q; }
    public long samples() { return samples; }
    public static int powerBand(double q) { return band(PE,q); }
    public static int brakeBand(double q) { return band(BE,q); }

    /** motorVolume=1 is the accepted B balance. No lookahead or recorded-time cursor. */
    public void render(ByteBuffer pcm,int frames,VvvfSynth.Control control,double motorVolume) {
        if(frames<0 || frames>pcm.remaining()/Short.BYTES) throw new IllegalArgumentException("PCM buffer too small");
        double targetQ=control.speedMps()*Q_PER_MPS;
        double load=control.powered()?control.load()*control.supplyRatio():0;
        int mode=load>0?(control.braking()?-1:1):0;
        double wantedMotor=Double.isFinite(motorVolume)?clamp(motorVolume,0,3):0;
        if(samples==0){q=targetQ;motorGain=wantedMotor;}
        if(mode==-1 && previousMode!=-1) brakeAge=0;
        previousMode=mode;
        for(int i=0;i<frames;i++){
            q+=(targetQ-q)*A85;
            power+=((mode==1?load:0)-power)*A25;
            brake+=((mode==-1 && q>=3.7?load:0)-brake)*A35;
            brakeMix+=((mode==-1 && q>=3.7?1:0)-brakeMix)*A35;
            motorGain+=(wantedMotor-motorGain)*A85;
            brakeAge=Math.min(1,brakeAge+1d/RATE);
            double active=power+brake, step=q/RATE;
            phase=wrap(phase+step);
            detunePlus=wrap(detunePlus+1.0015*step);
            detuneMinus=wrap(detuneMinus+.9983*step);
            detuneMotor=wrap(detuneMotor+1.002*step);
            int note=Math.max(0,band(NOTE_EDGES,q));
            carrier=wrap(carrier+(mode==1 && q<3.5?NOTES[note]:400)/RATE);
            // Interpolation at ~2.75 kHz control rate; sample-level envelopes retain 3 ms transitions.
            if((samples&15)==0){
                interp(CAL.pa,3.5,.25,q,pa);interp(CAL.ba,4,.25,q,ba);
                interp(CAL.ps,11.75,.25,q,ps);interp(CAL.bs,11.25,.25,q,bs);
                interp(CAL.mp,3,.75,q,mp);interp(CAL.mb,3,.75,q,mb);
                double db=at(CAL.gain[mode==1?0:mode==-1?2:4],0,.5,q);
                if(mode==-1) db+=7*(1-ramp(brakeAge,0,.85));
                targetGain=dbAmp(-Math.max(0,db));
                ceiling=at(CAL.gain[mode==-1?3:1],0,.5,q)+.7;
            }
            double early=power*(1-ramp(q,3.40,3.60))*ramp(q,0,.12);
            double ap=power*ramp(q,3.40,3.60)*(q<11.62?1:0);
            double ab=brake*(q<11.2?ramp(q,3.6,4.5):0);
            double inv=0;
            for(int k=0;k<12;k++){
                int a=PA_SHARED[k],b=BA_SHARED[k];
                double av=a<0?0:pa[a],bv=b<0?0:ba[b];
                if(k==1){if(a>=0)av=Math.max(.012,av);if(b>=0)bv=Math.max(.012,bv);}
                noteAmp[k]+=(early*CAL.notes[note][k]-noteAmp[k])*A3;
                sharedAmp[k]+=(ap*av+ab*bv-sharedAmp[k])*A11;
                inv+=(noteAmp[k]+sharedAmp[k])*sine((k+1)*carrier+CAL.notePhase[k]);
            }
            for(int k=0;k<REST.length;k++){
                int a=PA_REST[k],b=BA_REST[k];
                double x=ap*(a<0?0:pa[a])+ab*(b<0?0:ba[b]);
                restAmp[k]+=(x-restAmp[k])*A11;
                int m=REST[k][0],o=REST[k][1];double f=m*400+o*q;
                if(restAmp[k]>1e-8) inv+=restAmp[k]*sine(m*carrier+o*phase+CAL.restPhase[k])*bandWindow(f);
            }
            inv+=sync(PS,ps,powerAmp,CAL.pPhase,q>=11.62?power:0);
            inv+=sync(BS,bs,brakeAmp,CAL.bPhase,q>=11.2?brake:0);
            inv+=.09*(anchor(AP,powerBand(q),power,anchorP,CAL.anchorPPhase)
                +anchor(AB,brakeBand(q),brake,anchorB,CAL.anchorBPhase));

            int pwmNote=Math.max(0,band(PWM_NOTE_EDGES,q));
            pwm.step(q,mode,mode==1 && q<3.51?NOTES[pwmNote]:400);
            double line=pwm.line, force=pwm.force, field=pwm.field;
            double body=.34*bodyForce.process(force+.22*line)+.18*bodyField.process(field);
            double mids=.16*midLine.process(line)+.34*midForce.process(force);
            for(int j=0;j<modes.length;j++){
                double excite=j%3==0?force:j%3==1?.7*force+.3*line:line;
                double resonance=MODE_GAIN[j]*modes[j].process(excite);
                if(j<3)body+=resonance;else mids+=resonance;
            }
            double target=targetBand.process(inv);
            targetRms2+=(target*target-targetRms2)*A90;
            double low=lowBand.process(body), mid=midBand.process(mids), high=highBand.process(mids);
            lowRms2+=(low*low-lowRms2)*A90;midRms2+=(mid*mid-midRms2)*A90;highRms2+=(high*high-highRms2)*A90;
            double rms=Math.sqrt(Math.max(0,targetRms2));
            double gate=power*ramp(q,3.6,5.2)+brake;
            double texture=gate*(low*Math.min(2.8,.22*rms/(Math.sqrt(Math.max(0,lowRms2))+.008))
                +mid*Math.min(2.8,.16*rms/(Math.sqrt(Math.max(0,midRms2))+.008))
                +high*Math.min(2.8,.065*rms/(Math.sqrt(Math.max(0,highRms2))+.008)));

            double rot=ramp(q,.15,2.5)*(.28+.72*active)*(.30+.70*ramp(q,3,28));
            double motor=0,norm=0;
            for(int k=0;k<MO.length;k++)norm+=mp[k]*mp[k];
            norm=Math.max(.65,Math.sqrt(norm));
            for(int k=0;k<MO.length;k++){
                int o=MO[k];double weight=o==2||o==4?1:o==6||o==8?.72:.45;
                double a=.031*weight*(mp[k]*(1-brakeMix)+mb[k]*brakeMix)/norm*rot*ramp(q,3,7)*(1-ramp(o*q,800,1250));
                motor+=a*sine(o*phase+CAL.motorPhase[k]);
            }
            for(int k=0;k<OLD_MO.length;k++){
                int o=OLD_MO[k];double a=.38*OLD_MA[k]*rot*(1-ramp(o*q,2600,4200));
                double off=CAL.oldMotorPhase[k][0];
                motor+=a*(.78*sine(o*phase+off)+.22*sine(o*detuneMotor+1.002*off+CAL.oldMotorPhase[k][1]));
            }
            double raw=Math.tanh(3.4*highpass.process(lowpass.process(inv+texture+motorGain*motor)))/1.15;
            // V23-B's downward-only offline correction is indexed by speed and drive state.
            // The extra causal guard handles acceleration rates/loads not in the preview.
            gain+=(targetGain-gain)*(targetGain<gain?A25:A120);
            double value=raw*gain;
            double level=rmsBand.process(value);
            measuredRms2+=(level*level-measuredRms2)*A80;
            if(samples%882==0){
                double db=10*Math.log10(Math.max(1e-12,measuredRms2));
                if(mode!=0 && q>=3.6){
                    double wanted=Math.min(db,ceiling);
                    allowedDb=Math.min(wanted,Math.max(-32,allowedDb)+6.5*.02);
                    targetGuard=dbAmp(-clamp(db-allowedDb,0,16));
                }else{
                    allowedDb=db;targetGuard=1;
                }
            }
            guard+=(targetGuard-guard)*(targetGuard<guard?A15:A120);
            pcm.putShort((short)Math.round(clamp(value*guard,-.95,.95)*32767));
            samples++;
        }
    }

    private double sync(int[] orders,double[] table,double[] amps,double[][] offsets,double weight){
        double out=0;
        for(int k=0;k<orders.length;k++){
            int o=orders[k];double a=amps[k]+(table[k]*weight-amps[k])*A3;amps[k]=a;
            if(a>1e-8)out+=a*(.91*sine(o*phase+offsets[k][0])+.055*sine(o*detunePlus+offsets[k][1])
                +.035*sine(o*detuneMinus+offsets[k][2]))*bandWindow(o*q);
        }
        return out;
    }
    private double anchor(double[][] table,int b,double weight,double[] amps,double[] offsets){
        double out=0;
        for(int k=0;k<AO.length;k++){
            int o=AO[k];double target=b<0?0:table[b][k]*weight;
            double a=amps[k]+(target-amps[k])*A3;amps[k]=a;
            if(a>1e-8)out+=a*(.86*sine(o*phase+offsets[k])+.14*sine(o*detunePlus+offsets[k]+1.3/(2*Math.PI)))
                *(1-ramp(o*q,6200,8000));
        }
        return out;
    }
    private static int[] indices(int[][] list,boolean rest){
        int[] result=new int[rest?REST.length:12];java.util.Arrays.fill(result,-1);
        for(int k=0;k<result.length;k++){
            int m=rest?REST[k][0]:k+1,o=rest?REST[k][1]:0;
            for(int j=0;j<list.length;j++)if(list[j][0]==m && list[j][1]==o){result[k]=j;break;}
        }
        return result;
    }
    private static double at(double[] arr,double from,double step,double q){
        double p=clamp((q-from)/step,0,arr.length-1);
        int i=Math.min((int)p,arr.length-2);return arr[i]+(p-i)*(arr[i+1]-arr[i]);
    }
    private static void interp(double[][] arr,double from,double step,double q,double[] out){
        double p=clamp((q-from)/step,0,arr.length-1);
        int i=Math.min((int)p,arr.length-2);double f=p-i;
        for(int j=0;j<out.length;j++)out[j]=arr[i][j]+f*(arr[i+1][j]-arr[i][j]);
    }
    private static double bandWindow(double f){return (1-ramp(f,5600,6500))*ramp(f,65,100);}
    private static int band(double[] edges,double q){
        int i=-1;while(i+1<edges.length && q>=edges[i+1])i++;return i;
    }
    private static double alpha(double s){return 1-Math.exp(-1d/(RATE*s));}
    private static double dbAmp(double db){return Math.pow(10,db/20);}
    private static double clamp(double x,double min,double max){return Math.max(min,Math.min(max,x));}
    private static double ramp(double x,double a,double b){double u=clamp((x-a)/(b-a),0,1);return u*u*(3-2*u);}
    private static double wrap(double x){return x-Math.floor(x);}
    private static double sine(double x){double p=wrap(x)*SINE_SIZE;int i=(int)p;return SINE[i]+(p-i)*(SINE[i+1]-SINE[i]);}
    private static Filter bp(double b,double a1,double a2,double c1,double c2){
        return new Filter(new Biquad(b,2*b,b,a1,a2),new Biquad(1,-2,1,c1,c2));
    }
    private static Biquad peak(double hz,double quality){
        double gain=1/(1+Math.tan(Math.PI*hz/(quality*RATE)));
        return new Biquad(1-gain,0,gain-1,-2*gain*Math.cos(2*Math.PI*hz/RATE),2*gain-1);
    }
    private static final class Filter{
        final Biquad[] sections;Filter(Biquad... sections){this.sections=sections;}
        double process(double x){for(Biquad b:sections)x=b.process(x);return x;}
    }
    private static final class Biquad{
        final double b0,b1,b2,a1,a2;double z1,z2;
        Biquad(double b0,double b1,double b2,double a1,double a2){this.b0=b0;this.b1=b1;this.b2=b2;this.a1=a1;this.a2=a2;}
        double process(double x){double y=b0*x+z1;z1=b1*x-a1*y+z2;z2=b2*x-a2*y;return y;}
    }

    /** V22's fourfold three-phase PWM / winding and magnetic-force proxy, causal FIR decimation. */
    private static final class Pwm{
        private static final int SR=4*RATE;
        private static final double TRANS=1-Math.exp(-1d/(SR*.003)), ON=1-Math.exp(-1d/(SR*.025)),
            OFF=1-Math.exp(-1d/(SR*.04)), IR=1-Math.exp(-2*Math.PI*320/SR),
            RR=1-Math.exp(-2*Math.PI*1500/SR);
        private static final double[] RATIO={1,1.0015,.9982},GAIN={.51,.29,.20},OFFSET={.03,.271,.697},W={1,.72,.48};
        // scipy resample_poly(..., 1, 4), 81-tap Kaiser FIR; 40 oversampled samples of causal delay.
        private static final double[] FIR={0,-.000282649394796,-.000525791965429,-.000475416983723,0,
            .00073162852724,.00125463273087,.00106307976671,0,-.00148301296095,-.0024477084928,-.00200653136532,0,
            .0026512725192,.00427878875724,.00343848976766,0,-.00439479131279,-.00699581925274,-.00555497139192,0,
            .00696672908988,.011012871025,.00869881368759,0,-.0108557716105,-.0171721337464,-.0136063727672,0,
            .0172430846995,.0276474325182,.022320837133,0,-.0300335875386,-.0504711057058,-.0434944357429,0,
            .0741357049011,.15836902172,.224908142753,.250159141272};
        private final double[] p=OFFSET.clone(),c={.03*.71,.271*.71,.697*.71};
        private final double[][] current=new double[3][3],ripple=new double[3][3],history=new double[3][81];
        private final double[] v=new double[3],ref=new double[3],flux=new double[3];
        private int cursor,currentRegime=-1,oldRegime=-1;
        private double blend=1,gate,line,force,field;
        private static double triangle(double p){return 4*Math.abs(wrap(p)-.5)-1;}
        private static double carrier(int r,double p,double c,int k){return r<0?triangle(c):triangle(r*p+OFFSET[k]);}
        void step(double q,int mode,double fc){
            int b=mode==1?powerBand(q):mode==-1?brakeBand(q):-1;
            int next=b<0?-1:(mode==1?PR[b]:BR[b]);
            if(next!=currentRegime){oldRegime=currentRegime;currentRegime=next;blend=0;}
            double wanted=mode!=0 && (mode==1?q>.12:q>=4.5)?1:0;
            double mod=clamp(.15+q/25,.15,1.22);
            for(int sub=0;sub<4;sub++){
                blend+=(1-blend)*TRANS;gate+=(wanted-gate)*(wanted>gate?ON:OFF);
                double l=0,f=0,h=0;
                for(int k=0;k<3;k++){
                    p[k]=wrap(p[k]+RATIO[k]*q/SR);c[k]=wrap(c[k]+RATIO[k]*fc/SR);
                    double tr=carrier(currentRegime,p[k],c[k],k),tr0=carrier(oldRegime,p[k],c[k],k);
                    for(int j=0;j<3;j++){
                        double angle=2*p[k]+j/3d;ref[j]=mod*sine(angle);flux[j]=sine(angle+.25);
                        double a=ref[j]>=(currentRegime==0?0:tr)?1:-1;
                        double z=ref[j]>=(oldRegime==0?0:tr0)?1:-1;
                        v[j]=z+(a-z)*blend;
                    }
                    double neutral=(v[0]+v[1]+v[2])/3,ff=0,hh=0;
                    for(int j=0;j<3;j++){
                        double winding=v[j]-neutral;
                        current[k][j]+=(winding-current[k][j])*IR;
                        ripple[k][j]+=(winding-clamp(ref[j],-1,1)-ripple[k][j])*RR;
                        double r=ripple[k][j],a=current[k][j];
                        ff+=W[j]*(r*flux[j]+.24*r*r+.15*a*r);hh+=W[j]*a*a;
                    }
                    l+=GAIN[k]*(.68*(v[0]-v[1])+.24*(v[1]-v[2])+.08*(v[2]-v[0]));
                    f+=GAIN[k]*ff;h+=GAIN[k]*hh;
                }
                history[0][cursor]=gate*l;history[1][cursor]=gate*f;history[2][cursor]=gate*h;
                if(++cursor==81)cursor=0;
            }
            line=decimate(history[0]);force=decimate(history[1]);field=decimate(history[2]);
        }
        private double decimate(double[] a){
            int middle=(cursor+40)%81;double out=FIR[40]*a[middle];
            for(int i=0;i<40;i++){
                int left=(cursor+i)%81,right=(cursor+80-i)%81;
                out+=FIR[i]*(a[left]+a[right]);
            }
            return out;
        }
    }

    private record Calibration(double[][] notes,double[][] pa,double[][] ba,double[][] ps,double[][] bs,
        double[][] mp,double[][] mb,double[][] gain,double[] notePhase,double[] restPhase,
        double[][] pPhase,double[][] bPhase,double[][] oldMotorPhase,double[] motorPhase,
        double[] anchorPPhase,double[] anchorBPhase) {
        static Calibration load(){
            String path="/assets/create_train_controlling_systems/vvvf_calibration/siemens_gto_v23.bin.gz";
            try(var source=SiemensGtoV23Audio.class.getResourceAsStream(path)){
                if(source==null)throw new IOException("Missing "+path);
                try(var in=new DataInputStream(new GZIPInputStream(source))){
                    var result=new Calibration(amp(in,9,12),amp(in,34,PA.length),amp(in,30,BA.length),
                        amp(in,121,PS.length),amp(in,125,BS.length),amp(in,60,MO.length),amp(in,60,MO.length),
                        floats(in,5,97),floats(in,1,12)[0],floats(in,1,REST.length)[0],
                        floats(in,PS.length,3),floats(in,BS.length,3),floats(in,OLD_MO.length,2),
                        floats(in,1,MO.length)[0],floats(in,1,AO.length)[0],floats(in,1,AO.length)[0]);
                    if(in.read()!=-1)throw new IOException("Unexpected calibration data");
                    return result;
                }
            }catch(IOException e){throw new IllegalStateException("Invalid Siemens V23 calibration",e);}
        }
        private static double[][] amp(DataInputStream in,int rows,int cols)throws IOException{
            double[][] a=new double[rows][cols];
            for(double[] row:a)for(int j=0;j<row.length;j++){int n=in.readUnsignedByte();row[j]=n==0?0:dbAmp((n-255)*.4);}
            return a;
        }
        private static double[][] floats(DataInputStream in,int rows,int cols)throws IOException{
            double[][] a=new double[rows][cols];
            for(double[] row:a)for(int j=0;j<row.length;j++){row[j]=in.readFloat();if(!Double.isFinite(row[j]))throw new IOException("Non-finite parameter");}
            return a;
        }
    }
}
