import subprocess,re,sys
def run(): 
    subprocess.run("adb shell uiautomator dump /sdcard/u.xml",shell=True,capture_output=True)
    return subprocess.run("adb shell cat /sdcard/u.xml",shell=True,capture_output=True,text=True).stdout
x=run(); want=sys.argv[1]
for m in re.finditer(r'<node [^>]*>',x):
    n=m[0]; t=re.search(r' text="([^"]*)"',n)[1]; d=re.search(r'content-desc="([^"]*)"',n)[1]
    if t.startswith(want) or d.startswith(want):
        a,b,c,e=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())
        subprocess.run(f"adb shell input tap {(a+c)//2} {(b+e)//2}",shell=True); print("TAPPED",want); break
else: print("NOT FOUND",want, re.findall(r'(?:text|content-desc)="([^"]+)"',x))
