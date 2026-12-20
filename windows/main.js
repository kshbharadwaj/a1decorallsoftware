const {app,BrowserWindow,shell}=require('electron');
function createWindow(){
  const win=new BrowserWindow({width:1280,height:820,minWidth:900,minHeight:600,title:'A1 Decoration Admin',backgroundColor:'#fff0f7',autoHideMenuBar:true,webPreferences:{contextIsolation:true,nodeIntegration:false}});
  win.loadURL('https://aonegiftsanddecor.pages.dev/admin?v=windows');
  win.webContents.setWindowOpenHandler(({url})=>{shell.openExternal(url);return{action:'deny'}});
}
app.whenReady().then(createWindow);
app.on('window-all-closed',()=>{if(process.platform!=='darwin')app.quit()});
app.on('activate',()=>{if(BrowserWindow.getAllWindows().length===0)createWindow()});
