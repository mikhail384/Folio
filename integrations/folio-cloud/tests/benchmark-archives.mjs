// Run: node --expose-gc tests/benchmark-archives.mjs <baseline folio-cloud/lib>
// Synthetic payloads only; does not call network, store documents or need a service key.
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
import assert from 'node:assert/strict';
import {performance} from 'node:perf_hooks';
if(!process.argv[2])throw new Error('Provide baseline folio-cloud/lib directory');
const base=pathToFileURL(resolve(process.argv[2])+'/');
const [a,b]=await Promise.all([
 Promise.all(['relay.mjs','training-archive.mjs','profile-archive.mjs'].map(x=>import(new URL(x,base)))),
 Promise.all(['relay.mjs','training-archive.mjs','profile-archive.mjs'].map(x=>import(new URL('../lib/'+x,import.meta.url))))
]);
const [before,candidate]=[a,b];
const time=async(fn)=>{globalThis.gc?.();const start=performance.now(),heap=process.memoryUsage().heapUsed;const value=await fn();return {value,ms:performance.now()-start,heapDelta:process.memoryUsage().heapUsed-heap};};
const measure=async(label,fn,check)=>{const stats=[];for(let i=0;i<3;i++){const r=await time(fn);check(r.value);stats.push({ms:+r.ms.toFixed(2),heapMiB:+(r.heapDelta/1048576).toFixed(2)});}console.log(JSON.stringify({label,stats}));};
const bytes=new Uint8Array(12*1024*1024);for(let i=0;i<bytes.length;i++)bytes[i]=(31*i+191)&255;
const reference=Buffer.from(bytes).toString('base64url');
const examples=Array.from({length:500},(_,i)=>({format:'folio-training-example-v1',text:'Аа'+i,kind:'text',source:'manual',document_id:'synthetic',page_id:'page',strokes:Array.from({length:100},(_,j)=>({points:[i,j,.5,0,0,j+1,i+1,.75,0,0]}))}));
const profile={samples:Object.fromEntries(Array.from({length:120},(_,i)=>['label'+i,{advance:2,paths:Array.from({length:125},(_,j)=>Array.from({length:10},(_,k)=>[k,j%7,.75]))}]))};
const password='synthetic only password';
const trainingBefore=await before[1].exportExamples(examples,password),trainingCandidate=await candidate[1].exportExamples(examples,password);
const profileBefore=await before[2].exportProfile(profile,password),profileCandidate=await candidate[2].exportProfile(profile,password);
assert.deepEqual(await before[1].importExamples(trainingCandidate,password),examples);
assert.deepEqual(await candidate[1].importExamples(trainingBefore,password),examples);
assert.deepEqual(JSON.parse(JSON.stringify(await before[2].importProfile(profileCandidate,password))),profile);
assert.deepEqual(JSON.parse(JSON.stringify(await candidate[2].importProfile(profileBefore,password))),profile);
console.log(JSON.stringify({trainingArchiveBytes:Buffer.byteLength(trainingBefore),profileArchiveBytes:Buffer.byteLength(profileBefore),crossCompatibility:'all four directions passed'}));
for(const [name,modules] of [['baseline',before],['candidate',candidate]]){
 await measure(name+' encode 12 MiB',()=>modules[0].encode(bytes),v=>assert.equal(v,reference));
 await measure(name+' decode 12 MiB',()=>modules[0].unb64(reference),v=>assert.deepEqual(v,bytes));
 await measure(name+' export 50k strokes',()=>modules[1].exportExamples(examples,password),v=>assert.equal(JSON.parse(v).iterations,310000));
 await measure(name+' import 50k strokes',()=>modules[1].importExamples(trainingBefore,password),v=>assert.deepEqual(v,examples));
 await measure(name+' export 150k profile points',()=>modules[2].exportProfile(profile,password),v=>assert.equal(JSON.parse(v).iterations,310000));
 await measure(name+' import 150k profile points',()=>modules[2].importProfile(profileBefore,password),v=>assert.deepEqual(JSON.parse(JSON.stringify(v)),profile));
}
