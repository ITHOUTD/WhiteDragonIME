package com.whale.ime.compose.tools.playground

import kotlin.math.*
import kotlin.random.Random

enum class GameKind(val label: String, val sizes: IntArray) {
    RINGS("匈牙利环", intArrayOf(12,18,24)), LOOP("环面魔方", intArrayOf(3,4,5,6)),
    LIGHTS("熄灯游戏", intArrayOf(4,5,6,7)), UNTANGLE("平面图解结", intArrayOf(6,8,10,12)),
    NET("电路连通", intArrayOf(4,5,6,7)), TWIDDLE("矩阵旋转", intArrayOf(3,4,5,6)),
    ART("经典图案", intArrayOf(0,1,2,3,4)), LIFE("生命游戏", intArrayOf(16,24,32))
}
abstract class Game(val kind: GameKind, val size: Int, protected val rng: Random) {
    var moves = 0; private set
    private val history = ArrayDeque<Pair<IntArray,Int>>()
    abstract fun snapshot(): IntArray
    protected abstract fun load(a: IntArray)
    abstract fun reset()
    open fun won() = false
    protected fun record() { if(history.size >= 64) history.removeFirst(); history.add(snapshot() to moves); moves++ }
    protected fun clearHistory() { history.clear(); moves=0 }
    fun undo(): Boolean { val h=history.removeLastOrNull() ?: return false; load(h.first); moves=h.second; return true }
    // Host may persist this in its own storage. Only accept trusted, same-version snapshots.
    fun restore(a: IntArray, step: Int=0) { require(a.size==snapshot().size); load(a.copyOf()); history.clear(); moves=step.coerceAtLeast(0) }
}
fun makeGame(kind: GameKind, size: Int = kind.sizes.first(), rng: Random=Random.Default): Game {
    require(size in kind.sizes)
    return when(kind) {
        GameKind.RINGS -> Rings(size,rng); GameKind.LOOP -> Loop(size,rng); GameKind.LIGHTS -> Lights(size,rng)
        GameKind.UNTANGLE -> Untangle(size,rng); GameKind.NET -> Net(size,rng); GameKind.TWIDDLE -> Twiddle(size,rng)
        GameKind.ART -> Art(size,rng); GameKind.LIFE -> Life(size,rng)
    }
}
class Rings(n:Int, rng:Random=Random.Default): Game(GameKind.RINGS,n,rng) {
    // Two rings of n equally spaced positions, sharing the two geometric intersections.
    // Centers separated by one radius; intersection angles left +/-60°, right +/-120°.
    val paths=Array(2){IntArray(n){-1}}; val x:FloatArray; val y:FloatArray
    val target:IntArray; private var a:IntArray
    init {
        require(n%6==0)
        val xs=mutableListOf<Float>(); val ys=mutableListOf<Float>()
        for (r in 0..1) for(i in 0 until n) {
            val t=2*PI*i/n; val px=(if(r==0) .35 else .65)+.30*cos(t); val py=.5+.30*sin(t)
            val old=xs.indices.firstOrNull { abs(xs[it]-px)<1e-5 && abs(ys[it]-py)<1e-5 }
            val id=old ?: xs.size.also { xs.add(px.toFloat());ys.add(py.toFloat()) };paths[r][i]=id
        }
        x=xs.toFloatArray(); y=ys.toFloatArray(); target=IntArray(x.size){it}; a=target.copyOf(); reset()
    }
    fun tile(i:Int)=a[i]
    private fun shift(r:Int,d:Int) { val p=paths[r]; val old=a.copyOf(); for(i in p.indices) a[p[(i+d+p.size)%p.size]]=old[p[i]] }
    fun turn(r:Int,d:Int) { if(r !in 0..1 || d !in intArrayOf(-1,1)) return; record();shift(r,d) }
    override fun reset(){ a=target.copyOf();repeat(size*4){shift(rng.nextInt(2),if(rng.nextBoolean()) 1 else -1)};if(won())shift(0,1);clearHistory() }
    override fun won()=a.contentEquals(target)
    override fun snapshot()=a.copyOf(); override fun load(a:IntArray){this.a=a}
}
class Loop(n:Int,rng:Random=Random.Default):Game(GameKind.LOOP,n,rng){
    private var a=IntArray(n*n){it};fun tile(r:Int,c:Int)=a[r*size+c]
    private fun shift(row:Boolean,k:Int,d:Int){val old=a.copyOf();for(i in 0 until size){val j=(i+d+size)%size;val from=if(row)k*size+i else i*size+k;val to=if(row)k*size+j else j*size+k;a[to]=old[from]}}
    fun turn(row:Boolean,k:Int,d:Int){if(k !in 0 until size || abs(d)!=1)return;record();shift(row,k,d)}
    override fun reset(){a=IntArray(size*size){it};repeat(size*size*3){shift(rng.nextBoolean(),rng.nextInt(size),if(rng.nextBoolean())1 else -1)};if(won())shift(true,0,1);clearHistory()}
    override fun won()=a.indices.all{a[it]==it};override fun snapshot()=a.copyOf();override fun load(a:IntArray){this.a=a};init{reset()}
}
class Lights(n:Int,rng:Random=Random.Default):Game(GameKind.LIGHTS,n,rng){
    private var a=IntArray(n*n);fun lit(r:Int,c:Int)=a[r*size+c]!=0
    private fun flip(r:Int,c:Int){for((dr,dc) in arrayOf(0 to 0,-1 to 0,1 to 0,0 to -1,0 to 1)){val y=r+dr;val x=c+dc;if(y in 0 until size && x in 0 until size)a[y*size+x]=a[y*size+x] xor 1}}
    fun tap(r:Int,c:Int){if(r !in 0 until size || c !in 0 until size)return;record();flip(r,c)}
    override fun reset(){a.fill(0);repeat(size*size){if(rng.nextBoolean())flip(it/size,it%size)};if(won())flip(0,0);clearHistory()}
    override fun won()=a.all{it==0};override fun snapshot()=a.copyOf();override fun load(a:IntArray){this.a=a};init{reset()}
}
class Twiddle(n:Int,rng:Random=Random.Default):Game(GameKind.TWIDDLE,n,rng){
    private var a=IntArray(n*n){it};fun tile(r:Int,c:Int)=a[r*size+c]
    private fun rot(r:Int,c:Int,cw:Boolean){val i=r*size+c;val ids=intArrayOf(i,i+1,i+size+1,i+size);val old=ids.map{a[it]};for(k in 0..3)a[ids[(k+if(cw)1 else 3)%4]]=old[k]}
    fun turn(r:Int,c:Int,cw:Boolean){if(r !in 0 until size-1 || c !in 0 until size-1)return;record();rot(r,c,cw)}
    override fun reset(){a=IntArray(size*size){it};repeat(size*size*3){rot(rng.nextInt(size-1),rng.nextInt(size-1),rng.nextBoolean())};if(won())rot(0,0,true);clearHistory()}
    override fun won()=a.indices.all{a[it]==it};override fun snapshot()=a.copyOf();override fun load(a:IntArray){this.a=a};init{reset()}
}
class Untangle(n:Int,rng:Random=Random.Default):Game(GameKind.UNTANGLE,n,rng){
    val edges:List<Pair<Int,Int>> = (List(n){it to (it+1)%n}+(2 until n-1).map{0 to it})
    private var p=FloatArray(n*2);fun x(i:Int)=p[2*i];fun y(i:Int)=p[2*i+1]
    fun beginDrag(){record()};fun drag(i:Int,x:Float,y:Float){if(i in 0 until size){p[2*i]=x.coerceIn(.035f,.965f);p[2*i+1]=y.coerceIn(.035f,.965f)}}
    fun crossing(i:Int,j:Int):Boolean{val(a,b)=edges[i];val(c,d)=edges[j];if(a==c||a==d||b==c||b==d)return false
        fun cross(a:Int,b:Int,c:Int)=(x(b)-x(a))*(y(c)-y(a))-(y(b)-y(a))*(x(c)-x(a))
        fun on(a:Int,b:Int,c:Int)=x(c)>=min(x(a),x(b))-1e-6&&x(c)<=max(x(a),x(b))+1e-6&&y(c)>=min(y(a),y(b))-1e-6&&y(c)<=max(y(a),y(b))+1e-6
        val u=cross(a,b,c);val v=cross(a,b,d);val w=cross(c,d,a);val z=cross(c,d,b)
        return (u*v<0&&w*z<0)||(abs(u)<1e-6&&on(a,b,c))||(abs(v)<1e-6&&on(a,b,d))||(abs(w)<1e-6&&on(c,d,a))||(abs(z)<1e-6&&on(c,d,b))
    }
    fun edgeBad(i:Int)=edges.indices.any{it!=i&&crossing(i,it)}
    override fun won():Boolean{for(i in 0 until size)for(j in i+1 until size)if(hypot(x(i)-x(j),y(i)-y(j))<.035f)return false
        for(i in edges.indices)for(j in i+1 until edges.size)if(crossing(i,j))return false
        // No vertex may lie on an unrelated segment; incident segments must not overlap.
        for((a,b) in edges)for(c in 0 until size)if(c!=a&&c!=b){val dx=x(b)-x(a);val dy=y(b)-y(a);val den=dx*dx+dy*dy;if(den==0f)return false;val t=((x(c)-x(a))*dx+(y(c)-y(a))*dy)/den;if(t in 0f..1f&&hypot(x(c)-x(a)-t*dx,y(c)-y(a)-t*dy)<.006f)return false};return true}
    override fun reset(){repeat(64){val q=(0 until size).shuffled(rng);for(i in 0 until size){val t=2*PI*q[i]/size;p[2*i]=(.5+.43*cos(t)).toFloat();p[2*i+1]=(.5+.43*sin(t)).toFloat()};if(!won()){clearHistory();return}};clearHistory()}
    override fun snapshot()=IntArray(p.size){p[it].toRawBits()};override fun load(a:IntArray){p=FloatArray(a.size){Float.fromBits(a[it])}};init{reset()}
}
class Net(n:Int,rng:Random=Random.Default):Game(GameKind.NET,n,rng){
    // bit order N,E,S,W; generate a random spanning tree by DFS, then rotate tiles.
    private var a=IntArray(n*n);val source get()=(size/2)*size+size/2
    private val dr=intArrayOf(-1,0,1,0);private val dc=intArrayOf(0,1,0,-1)
    fun mask(i:Int)=a[i];private fun neighbor(i:Int,d:Int):Int{val r=i/size+dr[d];val c=i%size+dc[d];return if(r in 0 until size&&c in 0 until size)r*size+c else -1}
    private fun rot(i:Int){a[i]=((a[i] shl 1) or (a[i] ushr 3)) and 15}
    fun turn(i:Int){if(i !in a.indices)return;record();rot(i)}
    fun connected():BooleanArray{val seen=BooleanArray(a.size);val q=ArrayDeque<Int>();seen[source]=true;q.add(source);while(q.isNotEmpty()){val i=q.removeFirst();for(d in 0..3)if(a[i] and (1 shl d)!=0){val j=neighbor(i,d);if(j>=0&&!seen[j]&&a[j] and (1 shl ((d+2)%4))!=0){seen[j]=true;q.add(j)}}};return seen}
    override fun won():Boolean{if(!connected().all{it})return false;for(i in a.indices)for(d in 0..3)if(a[i] and (1 shl d)!=0){val j=neighbor(i,d);if(j<0||a[j] and (1 shl ((d+2)%4))==0)return false};return true}
    override fun reset(){a.fill(0);val seen=BooleanArray(a.size);val stack=ArrayDeque<Int>();seen[source]=true;stack.add(source);while(stack.isNotEmpty()){val i=stack.last();val ds=(0..3).filter{val j=neighbor(i,it);j>=0&&!seen[j]};if(ds.isEmpty())stack.removeLast()else{val d=ds.random(rng);val j=neighbor(i,d);a[i]=a[i] or (1 shl d);a[j]=a[j] or (1 shl ((d+2)%4));seen[j]=true;stack.add(j)}};for(i in a.indices)repeat(rng.nextInt(4)){rot(i)};if(won()){val i=a.indices.first{a[it]!=15};rot(i)};clearHistory()}
    override fun snapshot()=a.copyOf();override fun load(a:IntArray){this.a=a};init{reset()}
}
class Art(mode:Int,rng:Random=Random.Default):Game(GameKind.ART,mode,rng){
    private var a=intArrayOf(40,60);val p get()=a[0];val q get()=a[1]
    fun adjust(p:Int,q:Int){val x=p.coerceIn(0,100);val y=q.coerceIn(0,100);if(x==a[0]&&y==a[1])return;record();a[0]=x;a[1]=y}
    override fun reset(){a=intArrayOf(40,60);clearHistory()};override fun snapshot()=a.copyOf();override fun load(a:IntArray){this.a=a}
}
class Life(n:Int,rng:Random=Random.Default):Game(GameKind.LIFE,n,rng){
    private var a=IntArray(n*n);private var next=IntArray(n*n);fun alive(r:Int,c:Int)=a[r*size+c]!=0
    fun toggle(r:Int,c:Int){if(r !in 0 until size||c !in 0 until size)return;record();a[r*size+c]=a[r*size+c] xor 1}
    fun step(){record();for(r in 0 until size)for(c in 0 until size){var count=0;for(dr in -1..1)for(dc in -1..1)if(dr!=0||dc!=0){val y=r+dr;val x=c+dc;if(y in 0 until size&&x in 0 until size)count+=a[y*size+x]};val i=r*size+c;next[i]=if(count==3||(count==2&&a[i]==1))1 else 0};val t=a;a=next;next=t}
    fun clear(){record();a.fill(0)}
    override fun reset(){for(i in a.indices)a[i]=if(rng.nextInt(4)==0)1 else 0;clearHistory()}
    override fun snapshot()=a.copyOf();override fun load(a:IntArray){this.a=a};init{reset()}
}
