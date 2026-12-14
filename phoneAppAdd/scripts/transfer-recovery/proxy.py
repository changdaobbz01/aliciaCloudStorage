import http.client, http.server, json, re, socket, threading, urllib.parse, pathlib, sys, os
lab=pathlib.Path(os.environ['ALICIA_TRANSFER_LAB']).resolve()
lock=threading.RLock()
state=dict(mode='normal',sent=[],reads=[],aborts=0,completes=0,direct=0,sign=[],objects=[],offline=False,waiting=False)
release=threading.Event()
user=dict(id=87,phoneNumber="test",nickname="分片验收",role="USER",status="ACTIVE",createdAt="2026-12-12T00:00:00",storageQuotaBytes=1000000000,usedBytes=0,remainingBytes=1000000000,appRoles={})
class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def answer(self,code,body,headers=()):
        if not isinstance(body,bytes): body=json.dumps(body).encode()
        self.send_response(code)
        for k,v in headers:
            if k.lower() in ('content-type','content-disposition','accept-ranges'): self.send_header(k,v)
        self.send_header('Content-Length',str(len(body)));self.end_headers();self.wfile.write(body)
    def run(self):
        path=urllib.parse.urlsplit(self.path).path
        data=self.rfile.read(int(self.headers.get('Content-Length',0)))
        if path.startswith('/lab/'):
            with lock:
                action=path.split('/')[-1]
                if action in ('resume','cancel','lostcomplete','normal','small','download','pause'):
                    release.clear();state.clear();state.update(mode=action,sent=[],reads=[],aborts=0,completes=0,direct=0,sign=[],objects=[],offline=False,waiting=False)
                elif action=='online': state['offline']=False
                elif action=='release': release.set()
                self.answer(200,state)
            return
        if path.startswith('/api/identity/auth/'):
            self.answer(200,dict(token='isolated-device',refreshToken='isolated-refresh',user=user));return
        if path=='/api/cloud-profile/me': self.answer(200,user);return
        key=re.fullmatch(r'/object/([a-f0-9-]{36})',path)
        if key:
            with lock:
                fail=state['mode']=='download' and not state['objects']
                state['objects'].append([key[1],503 if fail else 200])
            if fail: self.answer(503,{});return
            files=list(lab.glob('objects-*/'+key[1]+'/final'))
            if len(files)!=1:self.answer(404,{});return
            self.answer(200,files[0].read_bytes(),[('content-type','application/octet-stream')]);return
        if not path.startswith('/api/storage/'):
            self.answer(404,{});return
        if state.get('offline') and '/multipart' in path:
            self.connection.shutdown(socket.SHUT_RDWR);return
        c=http.client.HTTPConnection("127.0.0.1",18764,timeout=35)
        try:
            h={k:v for k,v in self.headers.items() if k.lower() not in ('host','connection','accept-encoding')}
            c.request(self.command,self.path,data or None,h);r=c.getresponse();body=r.read();code=r.status;headers=r.getheaders()
        finally: c.close()
        with lock:
            if path=='/api/storage/files' and self.command=='POST' and code//100==2:state['direct']+=1
            signed=re.fullmatch(r'/api/storage/files/(\d+)/access-url',path)
            if signed and code//100==2:state['sign'].append(int(signed[1]))
        wait=False;drop=False
        if '/multipart' in path:
            with lock:
                part=re.search(r'/parts/(\d+)$',path)
                if code//100==2:
                    if part:
                        n=int(part[1]);state['sent'].append(n)
                        if state['mode']=='resume' and n==2 and not state.get('dropped'): drop=True
                        if state['mode'] in ('cancel','pause') and n==1:
                            state['waiting']=True;wait=True
                    elif self.command=='GET':
                        s=json.loads(body);state['reads'].append([s['status'],[p['partNumber'] for p in s['uploadedParts']]])
                    elif self.command=='DELETE':state['aborts']+=1
                    elif path.endswith('/complete'):
                        state['completes']+=1
                        if state['mode']=='lostcomplete' and not state.get('dropped'):drop=True
                    else: state['token']=json.loads(body)['uploadToken']
                if drop: state['dropped']=True;state['offline']=True
                with (lab/'requests.jsonl').open('a') as f:f.write(json.dumps([self.command,path,code,dict(state)])+'\n')
        if drop:self.connection.shutdown(socket.SHUT_RDWR);return
        if wait: release.wait(180)
        self.answer(code,body,headers)
    do_GET=do_POST=do_DELETE=run
http.server.ThreadingHTTPServer(('127.0.0.1',18765),Handler).serve_forever()
