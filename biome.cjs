const fs=require('fs');
let w; const dec=new TextDecoder(), enc=new TextEncoder();
const imports={'./rust_wasm_bg.js':{
__wbg___wbindgen_throw_5d9e815e6fdf150f:(p,n)=>{throw Error(dec.decode(new Uint8Array(w.memory.buffer,p,n)))},
__wbg_parse_23539455d6f8d64a:(p,n)=>{try{return JSON.parse(dec.decode(new Uint8Array(w.memory.buffer,p,n)))}finally{w.__wbindgen_free(p,n,1)}},
__wbg_stringify_708233af042413e0:(out,v)=>{const b=enc.encode(JSON.stringify(v));const p=w.__wbindgen_malloc(b.length,1);new Uint8Array(w.memory.buffer,p,b.length).set(b);const d=new DataView(w.memory.buffer);d.setInt32(out,p,true);d.setInt32(out+4,b.length,true)},
__wbindgen_init_externref_table:()=>{const t=w.__wbindgen_externrefs,i=t.grow(4);t.set(0,undefined);[undefined,null,true,false].forEach((v,j)=>t.set(i+j,v));}
}};
w=new WebAssembly.Instance(new WebAssembly.Module(fs.readFileSync(process.argv[2])),imports).exports;w.__wbindgen_start();
const seed=BigInt(process.argv[3]);const p=w.k_a(w.n_new(Number(BigInt.asIntN(32,seed)),Number(BigInt.asIntN(32,seed>>32n)),1,260300,9007199254740991,false));
const rl=require('readline').createInterface({input:process.stdin,crlfDelay:Infinity});
let hits=[];
rl.on('line',line=>{if(line==='!'){process.stdout.write(hits.join('\n')+(hits.length?'\n':'')+'!\n');hits=[];return;}const [x,z]=line.split(' ').map(Number);if(w.k_e(p,x*4+2,z*4+2,1,1)===6)hits.push(`${x} ${z}`);});
rl.on('close',()=>w.__wbg_k_free(p,0));
