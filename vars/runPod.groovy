def call(Map args, Closure body) {
  def cpus       = args.cpus ?: 4;
  def memory     = args.memory ?: "16Gi";
  def arch       = args.arch ?: "amd64";
  def cpuType    = args.cpuType ?: [];
  def gpus       = args.gpus ?: 0;
  def gpuType    = args.gpuType;
  def devShm     = args.devShm ?: false;
  def emulation  = args.emulation ?: false;
  def exclusive  = args.exclusive ?: false;
  def matlab     = args.matlab ?: false;
  def mounts     = args.mounts ?: [:];
  def image      = args.image ?: imageName(args.tag ?: "latest");

  def metadata = [
    'labels': [:]
  ]
  def spec = [
    'imagePullSecrets': [['name': 'registry-auth']],
    'nodeSelector': ['kubernetes.io/arch': arch],
    'affinity': [
      'podAntiAffinity': [
        'requiredDuringSchedulingIgnoredDuringExecution': [[
          'topologyKey': 'kubernetes.io/hostname',
          'labelSelector': [
            'matchExpressions': [[
              'key': 'exclusive',
              'operator': 'Exists' ]] ] ]] ] ],
    'volumes': [],
    'containers': [[
      'name': 'main',
      'image': image,
      'imagePullPolicy': 'Always',
      'command': ['sleep', '99999'],
      'securityContext': [
        'runAsUser': 1000,
        'runAsGroup': 1000],
      'resources': [
        'limits': [
          'cpu': cpus,
          'memory': memory]],
      'env': [[
        'name': 'PARALLEL',
        'value': cpus]],
      'volumeMounts': []]]]

  if (cpuType in String)
    cpuType = [cpuType]
  cpuType.each { cput ->
    spec['nodeSelector']["feature.node.kubernetes.io/cpu-cpuid.${cput.toUpperCase()}"] = "true"
  }

  if (emulation)
    spec['nodeSelector']['qemu-binfmt'] = "true"

  if (exclusive) {
    spec['nodeSelector']['exclusive'] = "performance"
    metadata['labels']['exclusive'] = "performance"
  }

  if (gpus) {
    def res = spec['containers'][0]['resources']['limits']
    if (gpuType in ['amd', 'mi210']) {
      res['amd.com/gpu'] = gpus
      if (gpuType != 'amd') {
        spec['nodeSelector']['amdgpu'] = gpuType
      }
    } else {
      res['nvidia.com/gpu'] = gpus
      spec['runtimeClassName'] = 'nvidia'
      if (gpuType && gpuType != 'nvidia') {
        spec['nodeSelector']['nvidia'] = gpuType
      }
    }
  }

  if (devShm) {
    spec['volumes'] << [
      'name': 'devshm',
      'emptyDir': [
        'medium': 'Memory']]
    spec['containers'][0]['volumeMounts'] << [
      'name': 'devshm',
      'mountPath': '/dev/shm']
  }

  if (matlab) {
    metadata['labels']['jenkins-matlab'] = 'true'
    spec['containers'][0]['envFrom'] = [['secretRef': ['name': 'jenkins-matlab']]]
  }

  mounts.each { pvc, path ->
    spec['volumes'] << [
      'name': pvc,
      'persistentVolumeClaim': [
        'claimName': pvc]]
    spec['containers'][0]['volumeMounts'] << [
      'name': pvc,
      'mountPath': path]
  }

  def yaml = writeYaml(returnText: true, data: ['spec': spec, 'metadata': metadata])
  podTemplate(inheritFrom: 'jnlp', yaml: yaml) {
    node(POD_LABEL) {
      if (args.checkout != false) {
        checkout scm
      }
      container('main') {
        body.call()
      }
    }
  }
}
