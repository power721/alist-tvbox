<template>
  <div class="page-container">
    <div class="page-header">
      <h1 class="page-title">系统配置</h1>
    </div>
    <el-row>
      <el-col :xs="23" :sm="23" :md="23" :lg="11" :xl="11">
        <el-card class="box-card">
          <template #header>
            <div class="card-header">
              <span>AList运行状态</span>
              <div>
                <el-button type="primary" v-if="store.aListStatus===0" @click="handleAList('start')">启动</el-button>
                <el-button type="warning" v-if="store.aListStatus!==0" @click="handleAList('restart')">重启</el-button>
                <el-button type="danger" v-if="store.aListStatus!==0" @click="handleAList('stop')">停止</el-button>
              </div>
            </div>
          </template>
          <el-switch
            v-model="aListStarted"
            inline-prompt
            :disabled="true"
            :active-text="store.aListStatus>=2?'运行中':'启动中'"
            inactive-text="停止中"
          />
          <span class="hint" v-if="aListStartTime">启动时间：{{ formatTime(aListStartTime) }}</span>
          <span class="hint warning" v-if="aListRestart">AList需要重启</span>
          <el-progress
            :percentage="percentage"
            :stroke-width="15"
            status="success"
            striped
            striped-flow
            :duration="duration"
            v-if="intervalId"
          />
        </el-card>

        <el-card class="box-card" v-if="store.aListStatus">
          <el-form :model="login" label-width="120px">
            <el-form-item prop="token" label="强制登录AList">
              <el-switch
                v-model="login.enabled"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
              />
            </el-form-item>
            <el-form-item prop="username" label="用户名">
              <el-input v-model="login.username"/>
            </el-form-item>
            <el-form-item prop="password" label="密码">
              <el-input v-model="login.password" type="password" show-password/>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="updateLogin">保存</el-button>
            </el-form-item>
          </el-form>
        </el-card>

        <el-card class="box-card">
          <el-form :model="form" label-width="120px">
            <el-form-item prop="enabledToken" label="安全订阅">
              <el-switch
                v-model="form.enabledToken"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
              />
              <span class="hint">建议外网开启，多个安全Token，逗号分割。</span>
            </el-form-item>
            <el-form-item prop="anonymousAccess" label="亲友共享">
              <el-switch
                v-model="form.anonymousAccess"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
              />
              <span class="hint">开启安全订阅后，无Token的旧订阅地址仍可访问，且配置内自动注入首个安全Token，亲友无需改地址。</span>
            </el-form-item>
            <el-form-item prop="token" label="安全Token">
              <el-input v-model="form.token" type="password" show-password/>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="updateToken">更新</el-button>
            </el-form-item>
          </el-form>
        </el-card>
        <el-card class="box-card">
          <el-form label-width="120px">
            <el-form-item label="T4接口">
              <el-switch
                v-model="t4Enabled"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
                @change="updateT4Enabled"
              />
              <span class="hint">跨平台壳子(无 jar 加载能力)的纯 HTTP 接入路,关闭后 /t4 全部 404。</span>
            </el-form-item>
            <el-form-item label="猫影视接入">
              <el-switch
                v-model="catT4Enabled"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
                @change="updateCatT4Enabled"
              />
              <span class="hint">T4 站点(插件源/YouTube)自动并入猫影视 node 配置接口站点列表,猫影视 App 内刷新配置即见。</span>
            </el-form-item>
            <el-form-item label="播放代理">
              <el-radio-group v-model="t4ProxyMode" @change="updateT4ProxyMode">
                <el-radio label="all">智能代理</el-radio>
                <el-radio label="direct">直连优先</el-radio>
              </el-radio-group>
              <span class="hint">智能代理(默认)兼容性最好;直连优先省服务器带宽,部分壳子可能播不出。</span>
            </el-form-item>
            <el-form-item label="仅独立地址">
              <el-switch
                v-model="t4StandaloneOnly"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
                @change="updateT4StandaloneOnly"
              />
              <span class="hint">开启后旧地址全部 404,只有下面的 T4 专用地址可用——Token 发给谁谁能用 T4,其他用户只能用 /sub。</span>
            </el-form-item>
            <el-form-item label="详情增强">
              <el-switch
                v-model="t4DetailEnhance"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
                @change="updateT4DetailEnhance"
              />
              <span class="hint">第三方插件源详情页经豆瓣/TMDB 补海报、简介、演职员,并清洗混淆选集名;短剧/音乐源自动跳过(可在订阅源管理按源强制)。</span>
            </el-form-item>
            <el-form-item label="增强优先级" v-if="t4DetailEnhance">
              <el-radio-group v-model="t4EnhancePriority" @change="updateT4EnhancePriority">
                <el-radio label="douban">豆瓣优先</el-radio>
                <el-radio label="tmdb">TMDB 优先</el-radio>
              </el-radio-group>
              <span class="hint">豆瓣优先用本地库零网络零配额,未命中自动回退另一源。</span>
            </el-form-item>
            <el-form-item label="T4地址">
              <el-link type="primary" :href="t4Url" target="_blank" class="t4-url">{{ t4Url }}</el-link>
              <el-button class="hint" @click="copyT4Url">复制</el-button>
              <span class="hint">
                {{ t4StandaloneOnly ? '仅此地址可用;重新生成或改 Token 后失效。' : '旧地址 /t4/{安全Token}/{订阅号} 与 /t4/{订阅号} 兼容保留仍可用;重新生成或改 Token 后旧专用地址失效。' }}
              </span>
            </el-form-item>
            <el-form-item label="T4Token">
              <el-input v-model="t4TokenInput" style="width: 200px" placeholder="自定义 Token"/>
              <el-button type="primary" class="hint" @click="saveT4Token">保存</el-button>
              <el-button class="hint" @click="resetT4Token">重新生成</el-button>
              <span class="hint">4-64 位字母/数字/中划线/下划线,不能是纯数字;留空点「重新生成」出随机串。</span>
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>

      <el-col :xs="23" :sm="23" :md="23" :lg="11" :xl="11">
        <el-card class="box-card">
          <el-form label-width="120px">
            <el-form-item label="计划时间">
              <el-time-picker v-model="scheduleTime"/>
              <el-button type="primary" @click="updateScheduleTime">更新</el-button>
              <span class="hint">自动签到的时间</span>
            </el-form-item>
          </el-form>
        </el-card>

        <el-card class="box-card" v-if="dockerVersion||appVersion||aListVersion">
          <template #header>
            <div class="card-header">
              <span>应用数据</span>
              <div>
                <el-button type="primary" plain @click="dialogVisible=true">高级设置</el-button>
              </div>
            </div>
          </template>
          <div v-if="appVersion">应用版本：{{ appVersion }}</div>
          <div v-if="appRemoteVersion&&compareVersion(appRemoteVersion,appVersion)>0">
            <el-tooltip
              class="box-item"
              effect="dark"
              :content="tooltip"
              placement="top"
            >
              最新版本：{{ appRemoteVersion }}，请重新运行安装脚本，升级应用。
            </el-tooltip>
            <div class="changelog" v-if="changelog">更新日志： {{ changelog }}</div>
          </div>
          <div v-if="aListVersion">AList版本：{{ aListVersion }}</div>
          <div v-if="aListRemoteVersion&&compareVersion(aListRemoteVersion,aListVersion)>0">
            <el-tooltip
              class="box-item"
              effect="dark"
              :content="tooltip"
              placement="top"
            >
              最新版本：{{ aListRemoteVersion }}，请重新运行安装脚本，升级应用。
            </el-tooltip>
          </div>
        </el-card>

        <el-card class="box-card" v-if="indexVersion">
          <template #header>
            <div class="card-header">索引数据</div>
          </template>
          <div>本地版本：{{ indexVersion }}</div>
          <div v-if="indexRemoteVersion&&indexRemoteVersion!=indexVersion">
            最新版本：{{ indexRemoteVersion }}，后台更新中。
          </div>
        </el-card>

        <el-card class="box-card" v-if="movieVersion&&!store.standalone">
          <template #header>
            <div class="card-header">豆瓣电影数据</div>
          </template>
          <el-form label-width="110px">
            <el-form-item label="海报墙混合模式">
              <el-switch
                v-model="mixSiteSource"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
                @change="updateMixed"
              />
            </el-form-item>
          </el-form>
          <div>本地版本：<a href="/#/meta">{{ movieVersion }}</a></div>
          <div v-if="movieRemoteVersion&&compareVersion(movieRemoteVersion,movieVersion)>0">
            最新版本：{{
              movieRemoteVersion
            }}，后台更新中。
          </div>
        </el-card>
        <el-card class="box-card" v-if="!store.standalone">
          <template #header>
            <div class="card-header">
              <span>YouTube 运行时</span>
              <div>
                <el-button type="primary" plain size="small" :loading="checking"
                           @click="loadYtdlp(true)">检查最新版本
                </el-button>
                <el-button type="primary" size="small" :loading="updating" :disabled="!ytdlp.available"
                           @click="updateYtdlp">手动更新
                </el-button>
              </div>
            </div>
          </template>
          <div>当前版本：{{ ytdlp.version || '未安装' }}</div>
          <div v-if="ytdlp.latest">最新版本：<a href="https://github.com/yt-dlp/yt-dlp/releases/latest"
                                                target="_blank" rel="noopener">{{ ytdlp.latest }}</a><template
              v-if="ytdlp.version && ytdlp.version !== ytdlp.latest">，可手动更新。
          </template><template v-else>，已是最新。</template>
          </div>
          <div v-else>最新版本：<a href="https://github.com/yt-dlp/yt-dlp/releases/latest" target="_blank"
                                   rel="noopener">获取失败</a>，可稍后重试。</div>
          <div v-if="!ytdlp.available">{{ ytdlp.message || '运行时不可用：未安装 python3 或下载未完成。' }}</div>
        </el-card>
        <el-card class="box-card" v-if="!store.xiaoya">
          <template #header>
            <div class="card-header">海报墙</div>
          </template>
          <el-form label-width="110px">
            <el-form-item label="海报墙混合模式">
              <el-switch
                v-model="mixSiteSource"
                inline-prompt
                active-text="开启"
                inactive-text="关闭"
                @change="updateMixed"
              />
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>
    </el-row>

    <el-dialog id="adv" v-model="dialogVisible" title="高级设置" width="60%">
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px">
        网盘相关配置(分享免转存、跨网盘秒传、账号·转存策略、分享校验·清理)已移动到「网盘账号」页面的「配置」对话框中。
      </el-alert>
      <el-form label-width="180px">
        <el-form-item label="开放Token认证URL">
          <el-select v-model="openTokenUrl" class="m-2" placeholder="Select">
            <el-option-group
              v-for="group in options"
              :key="group.label"
              :label="group.label"
            >
              <el-option
                v-for="item in group.options"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-option-group>
          </el-select>
          <el-input v-model="openTokenUrl"/>
          <el-button type="primary" @click="updateOpenTokenUrl">更新</el-button>
        </el-form-item>
        <el-form-item label="Client ID" v-if="openTokenUrl=='https://openapi.alipan.com/oauth/access_token'">
          <el-input v-model="apiClientId" type="text"/>
        </el-form-item>
        <el-form-item label="Client Secret" v-if="openTokenUrl=='https://openapi.alipan.com/oauth/access_token'">
          <el-input v-model="apiClientSecret" type="password" show-password/>
          <el-button type="primary" @click="updateOpenTokenUrl">更新</el-button>
        </el-form-item>
        <el-form-item label="TMDB API Key">
          <el-input v-model="tmdbApiKey" type="password" show-password/>
          <el-button type="primary" @click="updateTmdbApiKey">更新</el-button>
          <span class="hint" style="margin-left: 8px">v3 api key(32 位)或 v4 read access token(eyJ 开头)自动识别;
            <a href="https://www.themoviedb.org/settings/api" target="_blank" rel="noopener">到官网获取 →</a>
          </span>
        </el-form-item>
        <el-form-item label="TMDB 代理">
          <el-select v-model="tmdbApiHost" style="width: 320px"
                    filterable allow-create default-first-option
                    placeholder="选择预设,或输入自定义 CF Worker 反代地址">
            <el-option v-for="opt in tmdbApiHostOptions" :key="opt.value" :label="opt.label" :value="opt.value"/>
          </el-select>
          <el-button type="primary" class="hint" @click="updateTmdbApiHost">更新</el-button>
          <span class="hint" style="margin-left: 8px">可以手动输入代理地址，立即生效;多个地址逗号分隔自动轮询;
            <a href="/tmdb_proxy_worker.js" target="_blank" rel="noopener">自建 Worker 参考代码 →</a>
          </span>
        </el-form-item>
        <el-form-item label="115分享本地索引" v-if="has115Account">
          <el-button type="primary" :loading="index115Loading" @click="updateIndex115">下载</el-button>
          <el-button :loading="index115ForceLoading" @click="forceUpdateIndex115">强制更新</el-button>
          <el-tag v-if="index115Checking" type="info" style="margin-left: 8px">检查中</el-tag>
          <el-tag v-else-if="index115Check.error" type="danger" style="margin-left: 8px">检查失败</el-tag>
          <el-tag v-else-if="index115Check.hasUpdate" type="warning" style="margin-left: 8px">有更新</el-tag>
          <el-tag v-else type="success" style="margin-left: 8px">已是最新</el-tag>
          <span class="hint" style="margin-left: 8px">当前: {{ index115Check.localVersion || '未下载' }}　最新: {{ index115Check.remoteVersion || '-' }}</span>
        </el-form-item>
        <el-form-item label="User Agent">
          <el-input v-model="userAgent"/>
          <el-button type="primary" @click="setUserAgent">更新</el-button>
          <el-button type="primary" @click="currentUserAgent">当前UA</el-button>
          <el-button type="primary" @click="randomUserAgent">随机UA</el-button>
        </el-form-item>
        <el-form-item label="AList管理密码" v-if="!store.xiaoya">
          <el-input v-model="atvPass" style="width: 160px" type="password" show-password/>
          <el-button type="primary" class="hint" @click="resetAListPassword">重置</el-button>
        </el-form-item>
        <el-form-item label="AList TvBox API Key">
          <el-input v-model="apiKey" style="width: 300px" type="password" readonly show-password/>
          <el-button type="primary" class="hint" @click="resetApiKey">重置</el-button>
        </el-form-item>
        <el-form-item label="猫影视Basic Auth">
          <el-input v-model="basicAuthUser" style="width: 140px" readonly placeholder="用户名"/>
          <el-input v-model="basicAuthPass" style="width: 220px" type="password" readonly show-password placeholder="密码"/>
          <el-button type="primary" class="hint" @click="resetBasicAuth">重置</el-button>
        </el-form-item>
        <el-form-item label="夸克TV机器码">
          <el-input v-model="quarkDeviceId" style="width: 300px" type="text"/>
          <el-button type="primary" class="hint" @click="updateQuarkDeviceId">更新</el-button>
        </el-form-item>
        <el-form-item label="信任反代">
          <el-input v-model="trustedProxies" style="width: 300px" type="text"
                    placeholder="留空=始终采信转发头;配置后仅列表内地址的转发头被采信"/>
          <el-button type="primary" class="hint" @click="updateTrustedProxies">更新</el-button>
          <div class="hint" style="width: 100%">
            逗号分隔的反代地址(精确 IP 或 192.168.50./* 前缀)。留空维持默认:始终采信 X-Forwarded-For;
            配置后其它来源的请求一律按 TCP 对端地址记客户端 IP(登录限速/日志/播放同步按此口径)。
          </div>
        </el-form-item>
        <el-form-item label="Cookie地址">
          <a :href="currentUrl + '/ali/token/' + aliSecret" target="_blank">
            阿里 Token
          </a><span class="hint"></span>
          <a :href="currentUrl + '/ali/open/' + aliSecret" target="_blank">
            阿里 Open Token
          </a><span class="hint"></span>
          <a :href="currentUrl + '/quark/cookie/' + aliSecret" target="_blank">
            夸克 Cookie
          </a><span class="hint"></span>
          <a :href="currentUrl + '/uc/cookie/' + aliSecret" target="_blank">
            UC Cookie
          </a><span class="hint"></span>
          <a :href="currentUrl + '/115/cookie/' + aliSecret" target="_blank">
            115 Cookie
          </a><span class="hint"></span>
          <a :href="currentUrl + '/baidu/cookie/' + aliSecret" target="_blank">
            百度 Cookie
          </a><span class="hint"></span>
          <a :href="currentUrl + '/bili/cookie/' + aliSecret" target="_blank">
            B站 Cookie
          </a>
        </el-form-item>
        <div class="el-row">
          <el-form-item label="订阅替换阿里token地址">
            <el-switch
              v-model="replaceAliToken"
              inline-prompt
              active-text="开启"
              inactive-text="关闭"
              @change="updateReplaceAliToken"
            />
          </el-form-item>
          <el-form-item label="订阅域名支持HTTPS">
            <el-switch
              v-model="enableHttps"
              inline-prompt
              active-text="开启"
              inactive-text="关闭"
              @change="updateEnableHttps"
            />
          </el-form-item>
        </div>
        <div class="el-row">
          <el-form-item label="开启调试日志">
            <el-switch
              v-model="debugLog"
              inline-prompt
              active-text="开启"
              inactive-text="关闭"
              @change="updateDebugLog"
            />
          </el-form-item>
          <el-form-item label="开启AList调试模式">
            <el-switch
              v-model="aListDebug"
              inline-prompt
              active-text="开启"
              inactive-text="关闭"
              @change="updateAListDebug"
            />
          </el-form-item>
        </div>
        <el-form-item label="分片预读上限(MB)">
          <el-input v-model="aListReadAhead" style="width: 140px" type="text" placeholder="64"/>
          <el-button type="primary" class="hint" @click="updateAListReadAhead">更新</el-button>
          <div class="hint" style="width: 100%">
            多账号分片下载的预读内存上限(播放进度前方最多预读多少字节),默认64,0=不限;
            网盘下载速度远高于播放速度导致内存被占满时可调小。保存后需重启AList生效。
          </div>
        </el-form-item>
        <el-form-item>
          <el-button @click="resetAListToken">重置AList认证Token</el-button>
          <el-button @click="exportDatabase">导出数据库</el-button>
          <el-button @click="exportJsonDatabase">导出 JSON</el-button>
          <el-button @click="jsonImportVisible = true">导入 JSON</el-button>
          <el-button @click="openRemoteSync">远程同步配置</el-button>
        </el-form-item>
      </el-form>
      <template #footer>
      <span class="dialog-footer">
        <el-button @click="dialogVisible=false">关闭</el-button>
      </span>
      </template>
    </el-dialog>

    <el-dialog v-model="jsonImportVisible" title="导入 JSON 备份" width="520px">
      <el-alert
        title="覆盖恢复会清空纳入备份的业务数据后再导入，请谨慎操作。建议恢复完成后重启应用。"
        type="warning"
        show-icon
        :closable="false"
      />
      <el-form label-width="100px" style="margin-top: 12px">
        <el-form-item label="恢复模式">
          <el-radio-group v-model="jsonRestoreMode">
            <el-radio label="OVERWRITE">覆盖恢复</el-radio>
            <el-radio label="MERGE">合并恢复</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备份文件">
          <el-upload
            :auto-upload="false"
            :limit="1"
            accept=".zip"
            :on-change="handleJsonFileChange"
          >
            <el-button type="primary">选择 ZIP 文件</el-button>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="jsonImportVisible = false">取消</el-button>
        <el-button type="warning" :loading="jsonImporting" @click="importJsonDatabase">开始恢复</el-button>
      </template>
    </el-dialog>

    <RemoteSyncDialog ref="remoteSyncDialogRef" />

  </div>
</template>

<script setup lang="ts">
import {computed, onMounted, ref} from "vue";
import {ElMessage, ElMessageBox} from "element-plus";
import axios from "axios";
import clipBorad from "vue-clipboard3";
import {onUnmounted} from "@vue/runtime-core";
import {store} from "@/services/store";
import RemoteSyncDialog from './RemoteSyncDialog.vue'

const remoteSyncDialogRef = ref()

const openRemoteSync = () => {
  remoteSyncDialogRef.value.open()
}

const ytdlp = ref<any>({available: false, version: '', latest: '', python: ''})
const checking = ref(false)
const updating = ref(false)

const loadYtdlp = function (refresh = false) {
  checking.value = true
  axios.get("/api/youtube/ytdlp", {params: refresh ? {refresh: 1} : {}}).then(({data}) => {
    ytdlp.value = data
  }).finally(() => {
    checking.value = false
  })
}

const updateYtdlp = function () {
  updating.value = true
  axios.post("/api/youtube/ytdlp/update").then(({data}) => {
    if (data.updated) {
      ElMessage.success('已更新到 ' + data.version)
    } else {
      ElMessage.info(data.message || '无更新')
    }
    loadYtdlp(true)
  }).catch(() => {
    ElMessage.error('更新失败')
  }).finally(() => {
    updating.value = false
  })
}

let intervalId = 0
const currentUrl = window.location.origin
const percentage = ref<number>(0)
const duration = computed(() => Math.floor(percentage.value / 10))

const increase = () => {
  percentage.value += 1
  if (percentage.value > 100) {
    percentage.value = 100
  }
}

const options = [
  {
    label: '作者自建',
    options: [
      {label: 'ycyup', value: 'https://ycyup.cn/alipan/access_token'},
      {label: 'har01d', value: 'https://ali.har01d.cn/access_token'},
    ]
  },
  {
    label: 'TV Token',
    options: [
      {label: '本地代理', value: window.location.origin + '/ali/access_token'},
    ]
  },
  {
    label: '阿里',
    options: [
      {label: '阿里官方', value: 'https://openapi.alipan.com/oauth/access_token'}
    ]
  }
]
const tooltip = ref('curl -fsSL http://d.har01d.cn/alist-tvbox.sh | sudo bash')
const aListStarted = ref(false)
const aListRestart = ref(false)
const mixSiteSource = ref(false)
const replaceAliToken = ref(false)
const debugLog = ref(false)
const aListDebug = ref(false)
const aListReadAhead = ref('64')
const enableHttps = ref(false)
const autoCheckin = ref(false)
const dialogVisible = ref(false)
const has115Account = ref(false)
const index115Loading = ref(false)
const index115ForceLoading = ref(false)
const index115Checking = ref(false)
const index115Check = ref<{hasAccount: boolean, hasUpdate: boolean, localVersion: string, remoteVersion: string, error: string | null}>({hasAccount: false, hasUpdate: false, localVersion: '', remoteVersion: '', error: null})
const changelog = ref('')
const aListVersion = ref('')
const aListRemoteVersion = ref('')
const appVersion = ref(0)
const appRemoteVersion = ref(0)
const dockerVersion = ref('')
const indexVersion = ref('')
const indexRemoteVersion = ref('')
const movieVersion = ref(0)
const movieRemoteVersion = ref(0)
const cachedMovieVersion = ref(0)
const aListStartTime = ref('')
const openTokenUrl = ref('')
const dockerAddress = ref('')
const aliSecret = ref('')
const tmdbApiKey = ref('')
const tmdbApiHost = ref('')
const tmdbApiHostOptions = [
  {label: '官方 API(直连)', value: ''},
  {label: 'Worker 轮询池 - round robin', value: 'worker-pool'},
  {label: 'itv666 代理', value: 'http://tmdb.itv666.cc'},
  {label: 'NAStool 代理', value: 'https://tmdb.nastool.org'},
]
const userAgent = ref('')
const trustedProxies = ref('')
const atvPass = ref('')
const apiKey = ref('')
const {toClipboard} = clipBorad()
const t4Enabled = ref(true)
const catT4Enabled = ref(true)
const t4ProxyMode = ref('all')
const t4StandaloneOnly = ref(false)
const t4DetailEnhance = ref(false)
const t4EnhancePriority = ref('douban')
const t4Token = ref('')
const t4TokenInput = ref('')
const t4Url = computed(() => currentUrl + '/t4/' + t4Token.value)
const basicAuthUser = ref('')
const basicAuthPass = ref('')
const apiClientId = ref('')
const apiClientSecret = ref('')
const quarkDeviceId = ref('')
const scheduleTime = ref(new Date(2023, 6, 20, 8, 0))
const login = ref({
  username: '',
  password: '',
  enabled: false
})

const form = ref({
  token: '',
  enabledToken: true,
  anonymousAccess: false
})

const formatTime = (value: string | number) => {
  return new Date(value).toLocaleString('zh-cn')
}

// 比较版本号：支持语义化版本（1.2.3）和日期格式（1234.5678）
const compareVersion = (v1: string | number, v2: string | number): number => {
  const ver1 = String(v1).trim()
  const ver2 = String(v2).trim()

  // 如果任一版本为空，返回相等
  if (!ver1 || !ver2) return 0

  // 检测是否为语义化版本（包含至少一个点号且非纯数字）
  const isSemVer1 = ver1.includes('.') && !/^\d+\.\d+$/.test(ver1)
  const isSemVer2 = ver2.includes('.') && !/^\d+\.\d+$/.test(ver2)

  // 如果都是语义化版本，按段比较
  if (isSemVer1 && isSemVer2) {
    const parts1 = ver1.split('.').map(p => parseInt(p) || 0)
    const parts2 = ver2.split('.').map(p => parseInt(p) || 0)
    const maxLen = Math.max(parts1.length, parts2.length)

    for (let i = 0; i < maxLen; i++) {
      const p1 = parts1[i] || 0
      const p2 = parts2[i] || 0
      if (p1 > p2) return 1
      if (p1 < p2) return -1
    }
    return 0
  }

  // 否则转为浮点数比较（兼容旧的日期格式）
  const num1 = parseFloat(ver1)
  const num2 = parseFloat(ver2)

  if (isNaN(num1) || isNaN(num2)) return 0
  if (num1 > num2) return 1
  if (num1 < num2) return -1
  return 0
}

const updateToken = () => {
  axios.post('/api/token', form.value).then(({data}) => {
    form.value = data
    if (data.enabledToken) {
      ElMessage.success('成功开启安全订阅')
    } else {
      ElMessage.info('成功关闭安全订阅')
    }
  })
}

const resetAListToken = () => {
  axios.post('/api/alist/reset_token', {}).then(() => {
    ElMessage.success('AList认证Token重置成功')
  })
}

const updateOpenTokenUrl = () => {
  axios.post('/api/open-token-url', {
    url: openTokenUrl.value,
    clientId: apiClientId.value,
    clientSecret: apiClientSecret.value
  }).then(() => {
    ElMessage.success('更新成功，重启生效')
  })
}

const updateTmdbApiKey = () => {
  axios.post('/api/settings', {name: 'tmdb_api_key', value: tmdbApiKey.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateTmdbApiHost = () => {
  const posts: { name: string, value: string }[] = [{name: 'tmdb_api_host', value: tmdbApiHost.value}]
  // 图床与 API 分线路的预设(NAStool)落 tmdb_image_host,其余(官方/Worker 型,含自定义地址)一律清空走后端跟随 API 池
  posts.push({
    name: 'tmdb_image_host',
    value: tmdbApiHost.value === 'https://tmdb.nastool.org' ? 'https://img.nastool.org' : '',
  })
  Promise.all(posts.map(post => axios.post('/api/settings', post))).then(() => {
    ElMessage.success('更新成功')
  })
}

const currentUserAgent = () => {
  updateUserAgent('current')
}

const randomUserAgent = () => {
  updateUserAgent('')
}

const setUserAgent = () => {
  updateUserAgent(userAgent.value)
}

const updateUserAgent = (value: string) => {
  axios.post('/api/settings', {name: 'user_agent', value: value}).then(({data}) => {
    userAgent.value = data.value
    ElMessage.success('更新成功')
  })
}

const updateTrustedProxies = () => {
  axios.post('/api/settings', {name: 'trusted_proxies', value: trustedProxies.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const resetApiKey = () => {
  axios.post('/api/settings/apikey').then(({data}) => {
    apiKey.value = data
    ElMessage.success('重置成功')
  })
}

const updateT4Enabled = () => {
  axios.post('/api/settings', {name: 't4_enabled', value: t4Enabled.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateCatT4Enabled = () => {
  axios.post('/api/settings', {name: 'cat_t4_enabled', value: catT4Enabled.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateT4ProxyMode = () => {
  axios.post('/api/settings', {name: 't4_proxy_mode', value: t4ProxyMode.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateT4StandaloneOnly = () => {
  axios.post('/api/settings', {name: 't4_standalone_only', value: t4StandaloneOnly.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateT4DetailEnhance = () => {
  axios.post('/api/settings', {name: 't4_detail_enhance', value: t4DetailEnhance.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateT4EnhancePriority = () => {
  axios.post('/api/settings', {name: 't4_enhance_priority', value: t4EnhancePriority.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const copyT4Url = () => {
  if (!t4Token.value) {
    ElMessage.warning('T4 地址未就绪')
    return
  }
  // navigator.clipboard 仅安全上下文(https/localhost)可用,内网 http 下为 undefined,
  // 用 vue-clipboard3(execCommand 兜底)与订阅页复制同款
  toClipboard(t4Url.value).then(() => {
    ElMessage.success('已复制')
  }).catch(() => {
    ElMessage.error('复制失败')
  })
}

const saveT4Token = () => {
  const value = t4TokenInput.value.trim()
  if (!value) {
    ElMessage.warning('请输入自定义 Token')
    return
  }
  axios.post('/api/settings/t4-token', {name: 't4_token', value}).then(({data}) => {
    t4Token.value = data
    t4TokenInput.value = data
    ElMessage.success('已保存')
  }).catch(() => {
    ElMessage.error('保存失败,请检查 Token 格式(4-64 位字母/数字/中划线/下划线,非纯数字)')
  })
}

const resetT4Token = () => {
  ElMessageBox.confirm('重新生成会使存量壳子的 T4 地址全部失效,需改用新地址重新拉取配置。确定继续?', '提示', {type: 'warning'}).then(() => {
    axios.post('/api/settings/t4-token').then(({data}) => {
      t4Token.value = data
      t4TokenInput.value = data
      ElMessage.success('重置成功')
    })
  }).catch(() => {
  })
}

const resetAListPassword = () => {
  axios.post('/api/alist/password').then(({data}) => {
    atvPass.value = data
    ElMessage.success('重置成功，重启生效')
  })
}

const resetBasicAuth = () => {
  axios.post('/api/basic-auth-credentials/regenerate').then(({data}) => {
    basicAuthUser.value = data.username
    basicAuthPass.value = data.password
    ElMessage.success('重置成功')
  })
}

const updateMixed = () => {
  axios.post('/api/settings', {name: 'mix_site_source', value: mixSiteSource.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateReplaceAliToken = () => {
  axios.post('/api/settings', {name: 'replace_ali_token', value: replaceAliToken.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateEnableHttps = () => {
  axios.post('/api/settings', {name: 'enable_https', value: enableHttps.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateDebugLog = () => {
  axios.post('/api/settings', {name: 'debug_log', value: debugLog.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateAListDebug = () => {
  axios.post('/api/settings', {name: 'alist_debug', value: aListDebug.value}).then(() => {
    ElMessage.success('更新成功，重启生效')
  })
}

const updateAListReadAhead = () => {
  if (!/^\d+$/.test(aListReadAhead.value)) {
    ElMessage.warning('预读上限须为 0 或正整数(MB)')
    return
  }
  axios.post('/api/settings', {name: 'alist_read_ahead_limit', value: aListReadAhead.value}).then(() => {
    ElMessage.success('更新成功，重启生效')
  })
}

const updateQuarkDeviceId = () => {
  axios.post('/api/settings', {name: 'quark_device_id', value: quarkDeviceId.value}).then(() => {
    ElMessage.success('更新成功')
  })
}

const updateLogin = () => {
  axios.post('/api/alist/login', login.value).then(({data}) => {
    ElMessage.success('保存成功')
    login.value = data
  })
}

const exportDatabase = () => {
  window.location.href = '/api/settings/export' + '?t=' + new Date().getTime() + '&X-ACCESS-TOKEN=' + localStorage.getItem("token");
}

const jsonImportVisible = ref(false)
const jsonImporting = ref(false)
const jsonRestoreMode = ref<'OVERWRITE' | 'MERGE'>('OVERWRITE')
const jsonSelectedFile = ref<File | null>(null)

const exportJsonDatabase = () => {
  window.location.href = '/api/settings/export-json' + '?t=' + new Date().getTime() + '&X-ACCESS-TOKEN=' + localStorage.getItem("token");
}

const handleJsonFileChange = (uploadFile: any) => {
  jsonSelectedFile.value = uploadFile?.raw || null
}

const importJsonDatabase = async () => {
  if (!jsonSelectedFile.value) {
    ElMessage.warning('请选择备份文件')
    return
  }
  jsonImporting.value = true
  const formData = new FormData()
  formData.append('file', jsonSelectedFile.value)
  formData.append('mode', jsonRestoreMode.value)
  try {
    const {data} = await axios.post('/api/settings/import-json', formData, {
      headers: {'Content-Type': 'multipart/form-data'}
    })
    if (data.success) {
      ElMessage.success('恢复成功，建议重启应用')
      jsonImportVisible.value = false
    } else {
      ElMessage.error('恢复失败')
    }
  } catch (e) {
    ElMessage.error('恢复失败')
  } finally {
    jsonImporting.value = false
  }
}

const updateScheduleTime = () => {
  axios.post('/api/schedule', scheduleTime.value).then(() => {
    ElMessage.success('更新成功')
  })
}

const handleAList = (op: string) => {
  axios.post('/api/alist/' + op).then(() => {
    ElMessage.success('操作成功')
    setTimeout(() => getAListStatus(), 3000)
  })
}

const getAListStatus = () => {
  axios.get('/api/alist/status').then(({data}) => {
    increase()
    store.aListStatus = data
    aListStarted.value = data != 0
    if (data !== 1) {
      clearInterval(intervalId)
      intervalId = 0
    } else if (!intervalId) {
      percentage.value = 0
      intervalId = setInterval(getAListStatus, 1000)
    }
  })
}

const checkIndex115 = () => {
  index115Checking.value = true
  axios.get('/api/index115/check').then(({data}) => {
    index115Check.value = data
  }).catch(() => {
    index115Check.value = {hasAccount: true, hasUpdate: false, localVersion: '', remoteVersion: '', error: '检查失败'}
  }).finally(() => {
    index115Checking.value = false
  })
}

const updateIndex115 = () => {
  index115Loading.value = true
  axios.post('/api/index115/update').then(() => {
    ElMessage.success('115索引更新完成')
  }).catch((e) => {
    ElMessage.error('115索引更新失败：' + (e?.response?.data?.message || e.message))
  }).finally(() => {
    index115Loading.value = false
  })
}

const forceUpdateIndex115 = () => {
  index115ForceLoading.value = true
  axios.post('/api/index115/force').then(() => {
    ElMessage.success('115索引强制更新完成')
  }).catch((e) => {
    ElMessage.error('115索引强制更新失败：' + (e?.response?.data?.message || e.message))
  }).finally(() => {
    index115ForceLoading.value = false
  })
}

onMounted(() => {
  if (!store.standalone) {
    loadYtdlp()
  }
  axios.get('/api/basic-auth-credentials').then(({data}) => {
    basicAuthUser.value = data.username
    basicAuthPass.value = data.password
  }).catch(() => {})
  axios.get('/api/settings').then(({data}) => {
    form.value.token = data.token
    form.value.enabledToken = data.enabled_token === 'true'
    form.value.anonymousAccess = data.anonymous_access === 'true'
    scheduleTime.value = data.schedule_time || new Date(2023, 6, 20, 9, 0)
    aListStartTime.value = data.alist_start_time
    movieVersion.value = data.movie_version
    indexVersion.value = data.index_version
    dockerVersion.value = data.docker_version
    appVersion.value = data.app_version
    aListVersion.value = data.alist_version
    openTokenUrl.value = data.open_token_url
    dockerAddress.value = data.docker_address
    aliSecret.value = data.ali_secret
    tmdbApiKey.value = data.tmdb_api_key
    tmdbApiHost.value = data.tmdb_api_host || ''
    userAgent.value = data.user_agent
    trustedProxies.value = data.trusted_proxies || ''
    autoCheckin.value = data.auto_checkin === 'true'
    aListRestart.value = data.alist_restart_required === 'true'
    replaceAliToken.value = data.replace_ali_token === 'true'
    enableHttps.value = data.enable_https === 'true'
    debugLog.value = data.debug_log === 'true'
    aListDebug.value = data.alist_debug === 'true'
    aListReadAhead.value = data.alist_read_ahead_limit || '64'
    mixSiteSource.value = data.mix_site_source !== 'false'
    atvPass.value = data.atv_password
    apiKey.value = data.api_key
    t4Enabled.value = data.t4_enabled !== 'false'
    catT4Enabled.value = data.cat_t4_enabled !== 'false'
    t4ProxyMode.value = data.t4_proxy_mode === 'direct' ? 'direct' : 'all'
    t4StandaloneOnly.value = data.t4_standalone_only === 'true'
    t4DetailEnhance.value = data.t4_detail_enhance === 'true'
    t4EnhancePriority.value = data.t4_enhance_priority === 'tmdb' ? 'tmdb' : 'douban'
    t4Token.value = data.t4_token || ''
    t4TokenInput.value = t4Token.value
    apiClientId.value = data.open_api_client_id || ''
    apiClientSecret.value = data.open_api_client_secret || ''
    quarkDeviceId.value = data.quark_device_id || ''
    login.value.username = data.alist_username
    login.value.password = data.alist_password
    login.value.enabled = data.alist_login === 'true'
    if (store.standalone) {
      tooltip.value = 'curl -fsSL http://d.har01d.cn/install-service.sh | sudo bash'
    } else {
      tooltip.value = 'curl -fsSL http://d.har01d.cn/alist-tvbox.sh | sudo bash -s -- update -y'
    }
  })
  axios.get('/api/alist/status').then(({data}) => {
    store.aListStatus = data
    aListStarted.value = data != 0
    if (data === 1) {
      percentage.value = 0
      intervalId = setInterval(getAListStatus, 1000)
    }
  })
  axios.get('/api/versions').then(({data}) => {
    movieRemoteVersion.value = data.movie
    cachedMovieVersion.value = data.cachedMovie
    indexRemoteVersion.value = data.index
    appRemoteVersion.value = data.app
    aListRemoteVersion.value = data.alist
    changelog.value = data.changelog
  })
  axios.get('/api/index115/status').then(({data}) => {
    has115Account.value = data.hasAccount
    if (data.hasAccount) {
      checkIndex115()
    }
  })
})

onUnmounted(() => {
  clearInterval(intervalId)
})
</script>

<style>
.main {
  max-width: 1080px;
}

.el-col {
  margin-left: 24px;
}

.bottom {
  margin-bottom: 0px;
}

.warning {
  color: #e6a23c;
}

.append {
  margin-left: 6px;
  margin-right: 6px;
}

.hint {
  margin-left: 16px;
}

.t4-url {
  max-width: 300px;
  white-space: normal;
  word-break: break-all;
  vertical-align: middle;
  line-height: 1.4;
  margin-right: 8px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.box-card {
  margin-bottom: 12px;
}

.box-card .el-card__header {
  border-bottom: none;
  padding-bottom: 6px;
}

.box-card .el-card__body {
  padding-top: 6px;
}

.changelog {
  color: #67c23a;
}

@media only screen and (max-width: 1500px) {
  #adv {
    width: 80%;
  }
}

@media only screen and (max-width: 960px) {
  #adv {
    width: 96%;
  }
}
</style>
