<template>
  <div class="grid min-h-screen bg-surface lg:grid-cols-[0.95fr_1.05fr]">
    <section class="hidden bg-primary p-10 text-white lg:flex lg:flex-col lg:justify-between">
      <div>
        <p class="font-headline text-3xl font-extrabold">智能人岗匹配系统</p>
        <p class="mt-3 max-w-md text-white/70">连接个人能力图谱、企业岗位需求和平台治理能力的新一代 AI 招聘系统。</p>
      </div>
      <div class="rounded-3xl border border-white/15 bg-white/10 p-6 backdrop-blur">
        <p class="text-sm text-white/70">P0 主流程</p>
        <p class="mt-2 font-headline text-2xl font-bold">登录 → 简历解析 → 智能匹配 → 投递协同 → 管理监管</p>
      </div>
    </section>
    <main class="flex items-center justify-center p-6">
      <RouterView />
    </main>
  </div>
</template>
