<script setup lang="ts">
import { computed } from 'vue'

type InfoType = 'terms' | 'privacy' | 'security' | 'support' | 'help'

const props = defineProps<{ open: boolean; type: InfoType }>()
const emit = defineEmits<{ close: [] }>()

const content = computed(() => {
  if (props.type === 'privacy') {
    return {
      title: '隐私政策',
      desc: '我们仅在系统运行、账号认证、简历解析、岗位匹配和安全审计所必需的范围内处理您的信息。',
      items: [
        '账号信息用于身份识别、权限控制和登录安全校验。',
        '简历、岗位和企业资料用于能力图谱生成、人岗匹配、投递和邀约流程。',
        '上传文件仅用于解析和业务展示，不会用于与本系统无关的用途。',
        '系统会记录必要的操作日志，用于排查问题、保障账号安全和审计。',
        '如需修改或删除个人资料，可在个人中心或联系管理员处理。'
      ]
    }
  }
  if (props.type === 'security') {
    return {
      title: '内部安全协议',
      desc: '管理员账号拥有平台管理权限，使用时应遵守最小权限、真实操作和可追溯原则。',
      items: [
        '不得共享管理员账号、密码或登录凭证。',
        '仅可因教学、测试、运维或管理需要查看和处理平台数据。',
        '涉及用户、企业、简历、岗位等敏感数据的操作应确保来源真实、目的明确。',
        '发现异常登录、数据错误或接口异常时，应及时联系项目负责人或技术支持。',
        '所有管理操作可能被记录到安全日志中，用于问题追踪和责任审计。'
      ]
    }
  }
  if (props.type === 'support') {
    return {
      title: '联系技术支持',
      desc: '如果登录、注册、AI 解析或推荐匹配出现异常，请先确认后端、数据库和 AI 服务均已启动。',
      items: [
        '后端服务地址：当前前端配置的 API 地址。',
        '常见问题：账号密码错误、角色选择不一致、后端未启动、数据库未连接、AI 服务未启动。',
        '反馈问题时请提供：操作账号、页面路径、错误提示、浏览器控制台截图和后端日志。',
        '局域网联调时，请确认队友电脑能访问主机后端地址，且 Windows 防火墙已放行端口。'
      ]
    }
  }
  if (props.type === 'help') {
    return {
      title: '帮助文档',
      desc: '这里汇总系统常用操作说明，帮助个人、企业和管理员快速完成主要流程。',
      items: [
        '个人用户可在简历中心维护资料，在岗位推荐中查看匹配岗位，并在消息中心接收企业沟通。',
        '企业用户可发布岗位、调整岗位技能权重、查看候选人推荐，并向候选人发送邀约或消息。',
        'AI 解析结果仅作为辅助参考，简历、岗位和企业资料仍应以用户确认后的内容为准。',
        '如果页面提示请求失败，请确认后端、数据库、AI 服务和局域网访问地址是否正常。',
        '遇到无法解决的问题，可通过联系支持提交页面路径、账号角色、错误提示和日志截图。'
      ]
    }
  }
  return {
    title: '服务条款',
    desc: '使用本系统即表示您理解并同意按照教学、测试或授权业务场景使用平台功能。',
    items: [
      '请使用真实、合法、已授权的数据进行注册、简历维护、岗位发布和匹配分析。',
      '不得上传恶意文件、伪造身份信息，或利用系统进行与项目无关的操作。',
      'AI 解析和推荐结果仅作为辅助参考，最终招聘、投递和邀约决策应由使用者自行确认。',
      '平台可能因模型、网络、数据库或数据质量原因出现解析偏差，请以实际业务资料为准。',
      '继续使用代表您接受系统记录必要操作日志，以保障平台稳定和安全。'
    ]
  }
})
</script>

<template>
  <div v-if="open" class="fixed inset-0 z-[80] flex items-center justify-center bg-slate-950/45 p-4" @click.self="emit('close')">
    <section class="w-full max-w-[520px] rounded-2xl bg-white p-6 shadow-2xl">
      <div class="flex items-start justify-between gap-4">
        <div>
          <h3 class="text-xl font-extrabold text-slate-950">{{ content.title }}</h3>
          <p class="mt-2 text-sm leading-6 text-slate-600">{{ content.desc }}</p>
        </div>
        <button class="rounded-full px-2 py-1 text-xl leading-none text-slate-400 transition hover:bg-slate-100 hover:text-slate-700" type="button" @click="emit('close')">×</button>
      </div>
      <ul class="mt-5 space-y-3 text-sm leading-6 text-slate-700">
        <li v-for="item in content.items" :key="item" class="flex gap-2">
          <span class="mt-2 h-1.5 w-1.5 shrink-0 rounded-full bg-primary" />
          <span>{{ item }}</span>
        </li>
      </ul>
      <div class="mt-6 flex justify-end">
        <button class="rounded-lg bg-primary px-5 py-2 text-sm font-semibold text-white transition hover:bg-primary/90" type="button" @click="emit('close')">我知道了</button>
      </div>
    </section>
  </div>
</template>
