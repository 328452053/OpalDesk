import test from 'node:test';
import assert from 'node:assert/strict';
import { dispatchFileWorkspaceRequest, NativeFileWorkspaceHub } from '../js/native_file_workspace.js';

const fp = 'a'.repeat(64);
const file = {path:'/sdcard/Download/a.txt', name:'a.txt', size:6, modifiedMs:7, isDir:false};
test('native window file requests use only their pinned route, including after an await', async () => {
  let online = true;
  const transfers = [];
  const route = {fingerprint:fp, isOnline:()=>online, client:{
    list:async()=>({entries:[file]}),
  }};
  const request = (op,args) => dispatchFileWorkspaceRequest({route,op,args,
    transfer:(...args)=>{transfers.push(args);return true;},tasks:()=>[]});
  assert.equal(await request('download',{path:file.path,fingerprint:'b'.repeat(64)}),true);
  assert.equal(transfers[0][1],route);
  await assert.rejects(request('download',{path:'/sdcard/../outside'}),/Invalid remote path/);
  await assert.rejects(request('download',{path:'/sdcard\\../outside'}),/Invalid remote path/);
  route.client.list=async()=>{online=false;return {entries:[file]};};
  await assert.rejects(request('download',{path:file.path}),/disconnected/);
  assert.equal(transfers.length,1);
});

test('native retry validates persisted remote file version and device ownership',async()=>{
  const route={fingerprint:fp,isOnline:()=>true,client:{list:async()=>({entries:[file]})}};
  const task={id:'task',fingerprint:fp,path:file.path,direction:'download',state:'interrupted',total:6,version:7};
  let downloads=0;
  const retry=()=>dispatchFileWorkspaceRequest({route,op:'retry',args:{id:'task'},
    tasks:()=>[task],transfer:()=>++downloads});
  assert.equal(await retry(),1);
  task.version=8;
  await assert.rejects(retry(),/changed/);
  task.version=7;task.fingerprint='b'.repeat(64);
  await assert.rejects(retry(),/unavailable/);
  assert.equal(downloads,1);
});

test('closed native window retains a running task and refuses a second operation',async()=>{
  let resolve;
  const done=new Promise(r=>{resolve=r;});
  const route={fingerprint:fp,isOnline:()=>true,client:{list:async()=>({entries:[file]})}};
  const messages=[];
  const hub=new NativeFileWorkspaceHub({app:{companion:{fileRoutes:()=>[route]}},
    tasks:()=>[],transfer:()=>done});
  const entry={busy:false,closed:false,channel:{postMessage:m=>messages.push(m),close(){this.closed=true;}}};
  hub.windows.set(fp,entry);
  await hub.receive(fp,entry,{id:4,op:'ping'});
  const routeEpoch=messages.pop().result.routeEpoch;
  const operation=hub.receive(fp,entry,{id:1,op:'download',routeEpoch,args:{path:file.path}});
  await Promise.resolve();
  await hub.receive(fp,entry,{id:2,op:'delete',routeEpoch,args:{path:file.path}});
  assert.match(messages[0].error,/already running/);
  await hub.receive(fp,entry,{id:3,op:'list',args:{path:'/sdcard'}});
  assert.deepEqual(messages.find(message=>message.id===3).result.entries,[file]);
  await hub.receive(fp,entry,{op:'close'});
  assert.equal(hub.windows.get(fp),entry);
  resolve(true);
  await operation;
  assert.equal(hub.windows.has(fp),false);
  assert.equal(entry.channel.closed,true);
});

test('a reconnect between pings cannot authorize a file mutation using the previous listing', async () => {
  const writes=[], messages=[];
  const makeRoute = index => ({fingerprint:fp,isOnline:()=>true,client:{
    list:async()=>({entries:[file]}),
    deletePath:async path=>writes.push([index,path]),
    rename:async (...args)=>writes.push([index,...args]),
  }});
  let route=makeRoute(0);
  const hub=new NativeFileWorkspaceHub({app:{companion:{fileRoutes:()=>[route]}},tasks:()=>[],transfer:()=>true});
  const entry={busy:false,closed:false,channel:{postMessage:m=>messages.push(m)}};
  hub.windows.set(fp,entry);
  await hub.receive(fp,entry,{id:1,op:'list',args:{path:'/sdcard'}});
  const oldEpoch=messages.at(-1).result.routeEpoch;
  route=makeRoute(1); // No ping or offline observation in the native child.
  await hub.receive(fp,entry,{id:2,op:'delete',routeEpoch:oldEpoch,args:{path:file.path}});
  assert.match(messages.at(-1).error,/session changed/);
  assert.deepEqual(writes,[]);
  await hub.receive(fp,entry,{id:3,op:'list',args:{path:'/sdcard'}});
  const newEpoch=messages.at(-1).result.routeEpoch;
  assert.notEqual(oldEpoch,newEpoch);
  await hub.receive(fp,entry,{id:4,op:'delete',routeEpoch:newEpoch,args:{path:file.path}});
  assert.deepEqual(writes,[[1,file.path]]);
});
