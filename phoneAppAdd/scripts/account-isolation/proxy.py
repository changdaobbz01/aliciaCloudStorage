import base64
import http.client
import http.server
import json
import os
from pathlib import Path
import threading
import time
import urllib.parse

LAB=Path(os.environ['ALICIA_ACCOUNT_LAB']).resolve()
LOCK=threading.RLock();GATES={};RECORDS=[]
def public(gate):return {k:v for k,v in gate.items() if k!='event'}
def actor_of(authorization):
    try:
        payload=authorization.removeprefix('Bearer ').split('.')[1]
        return int(json.loads(base64.urlsafe_b64decode(payload+'='*(-len(payload)%4)))['sub'])
    except (ValueError,IndexError,KeyError):return None
def forward(port,method,path,data,headers):
    connection=http.client.HTTPConnection('127.0.0.1',port,timeout=30)
    try:
        connection.request(method,path,data or None,{k:v for k,v in headers.items() if k.lower() not in ['host','connection','accept-encoding']})
        response=connection.getresponse();return response.status,response.read(),response.getheaders()
    finally:connection.close()
class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def answer(self,code,body,headers=()):
        if not isinstance(body,bytes):body=json.dumps(body,ensure_ascii=False).encode()
        self.send_response(code)
        for key,value in headers:
            if key.lower() in ['content-type','content-disposition','location','cache-control']:self.send_header(key,value)
        self.send_header('Content-Length',str(len(body)));self.end_headers()
        try:self.wfile.write(body)
        except (BrokenPipeError,ConnectionResetError,ConnectionAbortedError):pass
    def run(self):
        parsed=urllib.parse.urlsplit(self.path);path=parsed.path
        query={k:v[-1] for k,v in urllib.parse.parse_qs(parsed.query).items()}
        data=self.rfile.read(int(self.headers.get('Content-Length',0)))
        actor=actor_of(self.headers.get('Authorization',''))
        if path in ['/lab/seed','/lab/demote']:
            target='/lab/seed' if path=='/lab/seed' else '/lab/demote/'+str(int(query['id']))
            code,body,headers=forward(18962,'POST',target,b'',{})
            self.answer(code,body,headers);return
        if path.startswith('/lab/'):
            action=path.rsplit('/',1)[-1]
            with LOCK:
                if action=='arm':
                    name=query['name'];assert name not in GATES
                    GATES[name]=dict(name=name,path=query['path'],method=query.get('method','GET'),actor=int(query['actor']),port=int(query.get('port','18965')),status=int(query.get('status','200')),claimed=False,seen=False,done=False,event=threading.Event())
                elif action=='release':GATES[query['name']]['event'].set()
                elif action=='reset':
                    for gate in GATES.values():gate['claimed']=True;gate['event'].set()
                self.answer(200,public(GATES[query['name']]) if query.get('name') in GATES else dict(gates={k:public(v) for k,v in GATES.items()},records=RECORDS))
            return
        gate=None
        with LOCK:
            for candidate in GATES.values():
                if not candidate['claimed'] and candidate['path']==path and candidate['actor']==actor and candidate['method']==self.command and candidate['port']==self.server.server_address[1]:
                    candidate['claimed']=True;gate=candidate;break
        if gate is not None and gate['status']!=200:code,body,headers=gate['status'],json.dumps({'error':'delayed-'+gate['name']}).encode(),[]
        elif path=='/api/app-package/version':code,body,headers=200,b'{"available":false,"versionName":"0.1.15","releaseNotes":"","downloadUrl":""}',[]
        elif path.startswith('/rag'):code,body,headers=404,b'{"error":"isolated rag disabled"}',[]
        elif path.startswith('/object/'):
            files=list(LAB.glob('objects-*/'+path.rsplit('/',1)[-1]+'/final'))
            code,body,headers=(200,files[0].read_bytes(),[('content-type','image/png')]) if len(files)==1 else (404,b'{}',[])
        else:code,body,headers=forward(18962 if path.startswith('/api/identity/') else 18964,self.command,self.path,data,self.headers)
        record=dict(method=self.command,path=self.path,actor=actor,status=code,port=self.server.server_address[1],gate=gate['name'] if gate else None)
        with LOCK:
            RECORDS.append(record)
            if gate is not None:gate['seen']=True;gate['responseStatus']=code
        if gate is not None:gate['event'].wait(timeout=25)
        try:self.answer(code,body,headers)
        finally:
            if gate is not None:
                with LOCK:gate['done']=True
    do_GET=do_POST=do_PUT=do_DELETE=run

servers=[http.server.ThreadingHTTPServer(('127.0.0.1',port),Handler) for port in [18965,18966]]
for server in servers:threading.Thread(target=server.serve_forever,daemon=True).start()
while not (LAB/'stop').exists():time.sleep(.2)
for server in servers:server.shutdown();server.server_close()
