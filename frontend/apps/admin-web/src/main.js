import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import '@shortlink/ui/styles.css'
import './style.css'
import App from './App.vue'
import router from './router'
import { configureAuthNamespace } from '@shortlink/ui/auth'

// F-H2：管理端令牌使用独立命名空间，不与用户端共用 localStorage key
configureAuthNamespace('admin')

createApp(App)
  .use(router)
  .use(ElementPlus, { locale: zhCn })
  .mount('#app')
