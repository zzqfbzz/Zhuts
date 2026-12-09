import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
public class HutDemo {
 record Pos(int x,int z) { int bx(){return x*16+8;} int bz(){return z*16+8;} }
 static final class Control {
  volatile boolean paused,stop; final Set<Process> processes=java.util.concurrent.ConcurrentHashMap.newKeySet();
  synchronized void check() throws InterruptedException {while(paused&&!stop)wait();if(stop||Thread.currentThread().isInterrupted())throw new InterruptedException("已停止");}
  synchronized void pause(boolean p){paused=p;notifyAll();}
  synchronized void cancel(){stop=true;paused=false;notifyAll();for(Process p:processes)p.destroyForcibly();}
 }
 record Config(long seed,int minX,int maxX,int minZ,int maxZ,int side,Path wasm,int threads) {}
 record Result(long candidates,long huts,long best,int max,Path hutFile,Path bestFile) {}
 record Event(int x,int z0,int z1,int delta) {}
 static Path dir;
 static final Comparator<Pos> ORDER=Comparator.comparingInt(Pos::x).thenComparingInt(Pos::z);
 static long seed(String s){s=s.trim();if(s.isEmpty())throw new IllegalArgumentException("请输入种子");try{return Long.parseLong(s);}catch(NumberFormatException e){return s.hashCode();}}
 static int low(int v){return -Math.floorDiv(8-v,16);} static int high(int v){return Math.floorDiv(v-8,16);}
 static Path engine(){Path p=dir.resolve("D5kFQx35THxP.simd.wasm");return Files.isRegularFile(p)?p:dir.resolve("gjaQGm85gIPG.wasm");}
 static String stats(long done,long total,long start){double sec=Math.max(.001,(System.nanoTime()-start)/1e9);return String.format(java.util.Locale.ROOT,"扫描 %,d / %,d (%.2f%%) | %,.0f 区域/秒 | %.1f 秒",done,total,100.0*done/Math.max(1,total),done/sec,sec);}
 static Result scan(Config c,Consumer<String> status,Control ctl) throws Exception {
  if(c.minX>c.maxX||c.minZ>c.maxZ||c.minX< -30000000||c.maxX>30000000||c.minZ< -30000000||c.maxZ>30000000)throw new IllegalArgumentException("坐标范围无效（-30000000 至 30000000）");
  if(c.side<1||c.side>3750001||c.threads<1)throw new IllegalArgumentException("窗口或线程数无效");
  if(!Files.isRegularFile(c.wasm))throw new IOException("找不到 WASM 文件");
  int ax=low(c.minX),bx=high(c.maxX),az=low(c.minZ),bz=high(c.maxZ);
  ArrayList<Pos> huts=new ArrayList<>();long candidateCount=0;
  if(ax<=bx&&az<=bz){int rx0=Math.floorDiv(ax,32),rx1=Math.floorDiv(bx,32),rz0=Math.floorDiv(az,32),rz1=Math.floorDiv(bz,32);long nz=rz1-rz0+1L,total=(rx1-rx0+1L)*nz;
   var next=new java.util.concurrent.atomic.AtomicLong();var done=new java.util.concurrent.atomic.AtomicLong();var cand=new java.util.concurrent.atomic.AtomicLong();long start=System.nanoTime();
   var pool=java.util.concurrent.Executors.newFixedThreadPool(c.threads);var completion=new java.util.concurrent.ExecutorCompletionService<java.util.List<Pos>>(pool);
   try{for(int t=0;t<c.threads;t++)completion.submit(()->{ArrayList<Pos> local=new ArrayList<>();Path err=Files.createTempFile("hut-worker-",".log");Process p=null;
    try{p=new ProcessBuilder("node",dir.resolve("biome.cjs").toString(),c.wasm.toAbsolutePath().toString(),Long.toString(c.seed)).redirectError(err.toFile()).start();ctl.processes.add(p);ctl.check();
     try(var out=new BufferedWriter(new OutputStreamWriter(p.getOutputStream(),StandardCharsets.UTF_8));var in=p.inputReader()){
      for(;;){ctl.check();long from=next.getAndAdd(256);if(from>=total)break;long end=Math.min(total,from+256);int n=0;
       for(long i=from;i<end;i++){int rx=rx0+(int)(i/nz),rz=rz0+(int)(i%nz);Random r=new Random(c.seed+rx*341873128712L+rz*132897987541L+14357620L);int x=rx*32+r.nextInt(24),z=rz*32+r.nextInt(24);if(x>=ax&&x<=bx&&z>=az&&z<=bz){out.write(x+" "+z+"\n");n++;}}
       out.write("!\n");out.flush();for(;;){String line=in.readLine();if(line==null)throw new IOException("WASM 计算失败: "+Files.readString(err));if(line.equals("!"))break;String[] a=line.split(" ");local.add(new Pos(Integer.parseInt(a[0]),Integer.parseInt(a[1])));}cand.addAndGet(n);done.addAndGet(end-from);
      }
     }if(p.waitFor()!=0)throw new IOException(Files.readString(err));return local;
    }finally{if(p!=null){ctl.processes.remove(p);p.destroyForcibly();}Files.deleteIfExists(err);}
   });int received=0;while(received<c.threads){ctl.check();var f=completion.poll(250,java.util.concurrent.TimeUnit.MILLISECONDS);if(f!=null){huts.addAll(f.get());received++;}status.accept(stats(done.get(),total,start));}candidateCount=cand.get();
   }finally{pool.shutdownNow();for(Process p:ctl.processes)p.destroyForcibly();}
  }
  ctl.check();status.accept("排序并构建窗口扫描事件…");huts.sort(ORDER);
  Path temp=Files.createTempDirectory("hut-v4-");Path hf=temp.resolve("huts.txt"),bf=temp.resolve("result.txt");
  try{try(var w=Files.newBufferedWriter(hf,StandardCharsets.UTF_8)){header(w);long i=0;for(Pos h:huts){if((i&4095)==0)ctl.check();row(w,++i,h.x,h.z,1);}}
   ArrayList<Event> events=new ArrayList<>();int lo=(c.side-1)/2,hi=c.side/2;
   for(Pos h:huts){int x0=Math.max(ax,h.x-hi),x1=Math.min(bx,h.x+lo),z0=Math.max(az,h.z-hi),z1=Math.min(bz,h.z+lo);events.add(new Event(x0,z0,z1+1,1));events.add(new Event(x1+1,z0,z1+1,-1));}
   events.sort(Comparator.comparingInt(Event::x));int[] zs=events.stream().flatMapToInt(e->java.util.stream.IntStream.of(e.z0,e.z1)).distinct().sorted().toArray();
   int max=events.isEmpty()?0:sweep(events,zs,0,null,ctl,status).max;long best;try(var w=Files.newBufferedWriter(bf,StandardCharsets.UTF_8)){header(w);best=events.isEmpty()?0:sweep(events,zs,max,w,ctl,status).count;}
   ctl.check();return new Result(candidateCount,huts.size(),best,max,hf,bf);
  }catch(Exception|Error e){Files.deleteIfExists(hf);Files.deleteIfExists(bf);Files.deleteIfExists(temp);throw e;}
 }
 static void header(BufferedWriter w)throws IOException{w.write("序号|坐标|数量\n");}
 static void row(BufferedWriter w,long i,int x,int z,int count)throws IOException{w.write(i+"|("+(x*16+8)+", "+(z*16+8)+")|"+count+"\n");}
 static class Tree {int n;int[] max,lazy;Tree(int n){this.n=n;max=new int[Math.multiplyExact(n,4)];lazy=new int[max.length];}void add(int a,int b,int d){add(1,0,n,a,b,d);}void add(int p,int l,int r,int a,int b,int d){if(a<=l&&r<=b){max[p]+=d;lazy[p]+=d;return;}int m=(l+r)/2;if(a<m)add(p*2,l,m,a,b,d);if(b>m)add(p*2+1,m,r,a,b,d);max[p]=lazy[p]+Math.max(max[p*2],max[p*2+1]);}void collect(int p,int l,int r,int carry,int target,int[] zs,ArrayList<int[]> ranges){if(max[p]+carry<target)return;if(r-l==1){ranges.add(new int[]{zs[l],zs[r]});return;}int m=(l+r)/2;collect(p*2,l,m,carry+lazy[p],target,zs,ranges);collect(p*2+1,m,r,carry+lazy[p],target,zs,ranges);}}
 record Sweep(int max,long count){}
 static Sweep sweep(ArrayList<Event> es,int[] zs,int target,BufferedWriter w,Control ctl,Consumer<String> status)throws Exception{Tree t=new Tree(zs.length-1);int max=0;long count=0;for(int i=0;i<es.size();){ctl.check();int x=es.get(i).x;do{Event e=es.get(i++);t.add(Arrays.binarySearch(zs,e.z0),Arrays.binarySearch(zs,e.z1),e.delta);}while(i<es.size()&&es.get(i).x==x);if(i==es.size())break;int end=es.get(i).x;max=Math.max(max,t.max[1]);if(w!=null&&t.max[1]==target){ArrayList<int[]> ranges=new ArrayList<>();t.collect(1,0,t.n,0,target,zs,ranges);for(int xx=x;xx<end;xx++)for(int[] range:ranges)for(int z=range[0];z<range[1];z++){if((count&4095)==0)ctl.check();row(w,++count,xx,z,target);}}if((i&1023)==0||i==es.size()-1)status.accept((w==null?"寻找最大值":"导出最佳窗口")+"："+i+" / "+es.size()+" | 已输出 "+count); }return new Sweep(max,count);}
 static void saveAll(Result r)throws IOException{Files.copy(r.bestFile,dir.resolve("result.txt"),StandardCopyOption.REPLACE_EXISTING);Files.copy(r.hutFile,dir.resolve("huts.txt"),StandardCopyOption.REPLACE_EXISTING);}
 static void cleanup(Result r){if(r!=null)try{Files.deleteIfExists(r.bestFile);Files.deleteIfExists(r.hutFile);Files.deleteIfExists(r.bestFile.getParent());}catch(IOException ignored){}}
 static void gui(){
  JFrame f=new JFrame("沼泽小屋计算器 · Java 26.3");f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);f.setSize(850,650);f.setMinimumSize(new Dimension(680,500));f.setLocationRelativeTo(null);
  JPanel root=new JPanel(new BorderLayout(12,12));root.setBorder(BorderFactory.createEmptyBorder(16,16,16,16));f.setContentPane(root);
  JPanel top=new JPanel(new GridBagLayout());GridBagConstraints g=new GridBagConstraints();g.insets=new Insets(4,5,4,5);g.fill=GridBagConstraints.HORIZONTAL;g.weightx=1;
  JTextField seed=new JTextField("12345"), minX=new JTextField("-10000"),maxX=new JTextField("10000"),minZ=new JTextField("-10000"),maxZ=new JTextField("10000"),wasm=new JTextField(engine().toString());JSpinner side=new JSpinner(new SpinnerNumberModel(17,1,3750001,1));
  java.util.function.BiConsumer<String,JComponent> add=(label,field)->{g.gridx=0;g.weightx=0;top.add(new JLabel(label),g);g.gridx=1;g.weightx=1;top.add(field,g);g.gridy++;};g.gridy=0;add.accept("世界种子",seed);
  JPanel xr=new JPanel(new GridLayout(1,3,6,0));xr.add(minX);xr.add(new JLabel("至",SwingConstants.CENTER));xr.add(maxX);add.accept("X 方块范围",xr);
  JPanel zr=new JPanel(new GridLayout(1,3,6,0));zr.add(minZ);zr.add(new JLabel("至",SwingConstants.CENTER));zr.add(maxZ);add.accept("Z 方块范围",zr);add.accept("窗口边长（区块）",side); JSpinner threads=new JSpinner(new SpinnerNumberModel(Math.max(1,Math.min(8,Runtime.getRuntime().availableProcessors())),1,256,1));add.accept("并行线程数",threads);
  JPanel wp=new JPanel(new BorderLayout(6,0));wp.add(wasm);JButton browse=new JButton("选择文件");wp.add(browse,BorderLayout.EAST);add.accept("WASM 引擎",wp);browse.addActionListener(e->{JFileChooser fc=new JFileChooser(dir.toFile());if(fc.showOpenDialog(f)==JFileChooser.APPROVE_OPTION)wasm.setText(fc.getSelectedFile().getAbsolutePath());});
  JPanel buttons=new JPanel(new FlowLayout(FlowLayout.LEFT));JButton start=new JButton("开始计算"),export=new JButton("导出结果…");export.setEnabled(false);JButton pause=new JButton("暂停"),stop=new JButton("停止");pause.setEnabled(false);stop.setEnabled(false);buttons.add(start);buttons.add(pause);buttons.add(stop);buttons.add(export);add.accept("",buttons);root.add(top,BorderLayout.NORTH);
  PagePanel bm=new PagePanel(),hm=new PagePanel();
  JTabbedPane tabs=new JTabbedPane();tabs.addTab("最佳窗口",bm);tabs.addTab("所有小屋",hm);root.add(tabs);
  JPanel bottom=new JPanel(new BorderLayout(4,4));JLabel status=new JLabel("就绪 · 默认 ±10000 方块，17×17 区块");JProgressBar bar=new JProgressBar(0,10000);bar.setStringPainted(true);bottom.add(status,BorderLayout.NORTH);bottom.add(bar,BorderLayout.SOUTH);root.add(bottom,BorderLayout.SOUTH);Result[] last={null};Control[] current={null};
  pause.addActionListener(e->{Control c=current[0];if(c!=null){c.pause(!c.paused);pause.setText(c.paused?"继续":"暂停");}});stop.addActionListener(e->{if(current[0]!=null){current[0].cancel();stop.setEnabled(false);pause.setEnabled(false);}});
  f.addWindowListener(new java.awt.event.WindowAdapter(){public void windowClosing(java.awt.event.WindowEvent e){if(current[0]!=null)current[0].cancel();cleanup(last[0]);}});
  start.addActionListener(e->{try{side.commitEdit();threads.commitEdit();Config c=new Config(seed(seed.getText()),Integer.parseInt(minX.getText().trim()),Integer.parseInt(maxX.getText().trim()),Integer.parseInt(minZ.getText().trim()),Integer.parseInt(maxZ.getText().trim()),(Integer)side.getValue(),Path.of(wasm.getText().trim()),(Integer)threads.getValue());start.setEnabled(false);export.setEnabled(false);pause.setEnabled(true);stop.setEnabled(true);pause.setText("暂停");bar.setValue(0);bar.setIndeterminate(true);bm.set(null,0);hm.set(null,0);cleanup(last[0]);last[0]=null;Control ctl=new Control();current[0]=ctl;
   new SwingWorker<Result,String>(){protected Result doInBackground()throws Exception{Result r=scan(c,this::publish,ctl);try{saveAll(r);}catch(Exception ex){cleanup(r);throw ex;}return r;}protected void process(java.util.List<String> s){String msg=s.get(s.size()-1);status.setText((ctl.paused?"暂停 · ":"")+msg);var m=java.util.regex.Pattern.compile("\\(([0-9.]+)%\\)").matcher(msg);if(m.find()){bar.setIndeterminate(false);bar.setValue((int)(Double.parseDouble(m.group(1))*100));}else bar.setIndeterminate(true);}protected void done(){try{Result r=get();last[0]=r;bm.set(r.bestFile,r.best);hm.set(r.hutFile,r.huts);status.setText("完成：候选 "+r.candidates+" | 小屋 "+r.huts+" | 最大数量 "+r.max+" | 并列位置 "+r.best);bar.setValue(10000);export.setEnabled(true);}catch(Exception ex){Throwable cause=ex.getCause()==null?ex:ex.getCause();status.setText(ctl.stop?"已停止":"计算失败");if(!ctl.stop)JOptionPane.showMessageDialog(f,cause.toString(),"错误",JOptionPane.ERROR_MESSAGE);}finally{current[0]=null;start.setEnabled(true);pause.setEnabled(false);stop.setEnabled(false);bar.setIndeterminate(false);}}}.execute();
  }catch(Exception ex){JOptionPane.showMessageDialog(f,"请检查输入："+ex.getMessage());}});
  export.addActionListener(e->{if(last[0]==null)return;JFileChooser fc=new JFileChooser(dir.toFile());fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);if(fc.showSaveDialog(f)==JFileChooser.APPROVE_OPTION){Result r=last[0];Path p=fc.getSelectedFile().toPath();export.setEnabled(false);start.setEnabled(false);new SwingWorker<Void,Void>(){protected Void doInBackground()throws Exception{Files.createDirectories(p);Files.copy(r.bestFile,p.resolve("result.txt"),StandardCopyOption.REPLACE_EXISTING);Files.copy(r.hutFile,p.resolve("huts.txt"),StandardCopyOption.REPLACE_EXISTING);return null;}protected void done(){try{get();JOptionPane.showMessageDialog(f,"导出完成");}catch(Exception ex){JOptionPane.showMessageDialog(f,ex.toString());}finally{export.setEnabled(true);start.setEnabled(true);}}}.execute();}});
  f.setVisible(true);
 }
 static class PagePanel extends JPanel {final int size=500;long total,page;Path file;final DefaultTableModel model=new DefaultTableModel(new Object[]{"序号","坐标 (X, Z)","数量"},0){public boolean isCellEditable(int r,int c){return false;}};final JLabel label=new JLabel();final JButton prev=new JButton("上一页"),next=new JButton("下一页");final ArrayList<Long> offsets=new ArrayList<>();PagePanel(){super(new BorderLayout());add(new JScrollPane(new JTable(model)));JPanel b=new JPanel();b.add(prev);b.add(label);b.add(next);add(b,BorderLayout.SOUTH);prev.addActionListener(e->{page--;load();});next.addActionListener(e->{page++;load();});set(null,0);}void set(Path f,long n){file=f;total=n;page=0;offsets.clear();load();}void load(){model.setRowCount(0);prev.setEnabled(false);next.setEnabled(false);if(file==null||total==0){label.setText("无结果");return;}try(var in=new RandomAccessFile(file.toFile(),"r")){if(offsets.isEmpty()){in.readLine();offsets.add(in.getFilePointer());}in.seek(offsets.get((int)page));for(int i=0;i<size;i++){String line=in.readLine();if(line==null)break;model.addRow(line.split("\\|",-1));}if(offsets.size()==page+1)offsets.add(in.getFilePointer());label.setText("第 "+(page+1)+" / "+((total+size-1)/size)+" 页 · 共 "+total+" 条");prev.setEnabled(page>0);next.setEnabled((page+1)*size<total);}catch(IOException e){label.setText(e.toString());}}}
 public static void main(String[] args)throws Exception{dir=Path.of(HutDemo.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath();if(!Files.isDirectory(dir))dir=dir.getParent();if(args.length==0){SwingUtilities.invokeLater(()->{try{UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());}catch(Exception ignored){}gui();});return;}Path w=args.length>1?Path.of(args[1]):engine();int s=args.length>2?Integer.parseInt(args[2]):17;int[] b={-10000,10000,-10000,10000};if(args.length==7||args.length==8)for(int i=0;i<4;i++)b[i]=Integer.parseInt(args[i+3]);else if(args.length>3)throw new IllegalArgumentException("需要四个范围参数");int threads=args.length==8?Integer.parseInt(args[7]):Math.max(1,Math.min(8,Runtime.getRuntime().availableProcessors()));Result r=scan(new Config(seed(args[0]),b[0],b[1],b[2],b[3],s,w,threads),System.err::println,new Control());try{saveAll(r);System.out.println("candidates="+r.candidates+" huts="+r.huts+" max="+r.max+" tied="+r.best);}finally{cleanup(r);}}
}
