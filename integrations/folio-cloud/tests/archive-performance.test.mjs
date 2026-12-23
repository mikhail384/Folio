import {test} from 'node:test';
import assert from 'node:assert/strict';
import {encode,unb64,seal,open} from '../lib/relay.mjs';
import {exportProfile,importProfile} from '../lib/profile-archive.mjs';
import {exportExamples,importExamples} from '../lib/training-archive.mjs';

// Include the original 8 KiB chunk boundaries and all tail lengths.
test('base64url binary data is unchanged at chunk boundaries',()=>{
 for(const size of [1,2,3,8191,8192,8193,16384,16385,12*1024*1024]){
  const bytes=new Uint8Array(size);for(let i=0;i<size;i++)bytes[i]=(31*i+191)&255;
  const reference=Buffer.from(bytes).toString('base64url');
  assert.equal(encode(bytes),reference);assert.deepEqual(unb64(reference),bytes);
 }
 for(const malformed of ['', 'A', 'abc=', 'abc\n', 'a+b', 'a/b', null, 23])assert.throws(()=>unb64(malformed));
});

test('encrypted relay snapshots with 50,000 strokes retain exact content and direction',async()=>{
 const key=encode(new Uint8Array(32).fill(41));
 const value={strokes:Array.from({length:50000},(_,i)=>({id:i,layer:i%9,points:[i,i+1,.5,0,0]}))};
 const encrypted=await seal(key,value,'request');assert.deepEqual(await open(key,encrypted,'request'),value);
 await assert.rejects(open(key,encrypted,'response'));
});

test('large portable training archives preserve all 50,000 strokes and their order',async()=>{
 const examples=Array.from({length:500},(_,i)=>({format:'folio-training-example-v1',text:'Аа'+i,kind:'text',source:'manual',document_id:'synthetic',page_id:'page',strokes:Array.from({length:100},(_,j)=>({points:[i,j,.5,0,0,j+1,i+1,.75,0,0]}))}));
 const password='test password only';const archive=await exportExamples(examples,password);const header=JSON.parse(archive);
 assert.equal(header.format,'folio-training-portable-v1');assert.equal(header.kdf,'PBKDF2-SHA256');assert.equal(header.iterations,310000);
 assert.deepEqual(await importExamples(archive,password),examples);await assert.rejects(importExamples(archive,'wrong password'));
});

test('portable profile keeps every point and stroke across near-limit transfer',async()=>{
 const profile={samples:Object.fromEntries(Array.from({length:120},(_,i)=>['label'+i,{advance:2,paths:Array.from({length:125},(_,j)=>Array.from({length:10},(_,k)=>[k,j%7,.75]))}]))};
 const password='synthetic password';const archive=await exportProfile(profile,password);
 assert.equal(JSON.parse(archive).iterations,310000);assert.deepEqual(JSON.parse(JSON.stringify(await importProfile(archive,password))),profile);
});
