require "tmpdir"
require_relative "versions"

def reject_change(message)
  yield
  raise "Expected failure"
rescue RuntimeError => error
  raise unless error.message.include?(message)
end

Dir.mktmpdir do |root|
  Dir.mkdir("#{root}/fastlane")
  Dir.chdir("#{root}/fastlane") do
    ios, android = Versions::PROJECTS.values.map(&:first)
    [ios, android, Versions::HISTORY].each do |path|
      FileUtils.mkdir_p(File.dirname(path))
      FileUtils.cp(File.expand_path(path, __dir__), path)
    end
    current = JSON.parse(File.read(Versions::HISTORY)).last
    version = "#{current['version'].split('.').first.to_i + 1}.3.4"
    number = current["build"] + 1
    changes = { "shared" => [], "ios" => ["Apple"], "android" => [] }
    File.write(Versions::PENDING, JSON.generate(changes))
    reject_change("numeric") { Versions.prepare("1.2") }
    reject_change("increase") { Versions.prepare(current["version"]) }
    reject_change("Missing android") { Versions.prepare(version) }
    changes["shared"] << "Both"
    changes["android"] << "Droid"
    File.write(Versions::PENDING, JSON.generate(changes))
    original = File.read(android)
    File.write(android, original.sub(/versionCode = \d+/, "versionCode = 0"))
    reject_change("inconsistent") { Versions.prepare(version) }
    File.write(android, original)
    Versions.prepare(version)
    raise unless File.read(ios).scan("MARKETING_VERSION = #{version};").size == 4
    raise unless File.read(ios).scan("CURRENT_PROJECT_VERSION = #{number};").size == 4
    raise unless File.read(android).include?(%Q(versionName = "#{version}"))
    raise unless File.read(android).include?("versionCode = #{number}\n")
    raise unless Versions.release(:ios, "v#{version}") == "- Both\n- Apple"
    raise unless Versions.release(:android, "android-v#{version}") == "- Both\n- Droid"
    reject_change("Expected v") { Versions.release(:ios, "android-v#{version}") }
    reject_change("increase") { Versions.prepare(version) }
    File.write(Versions::PENDING, JSON.generate(changes))
    reject_change("before tagging") { Versions.release(:android, "android-v#{version}") }
    File.write(ios, File.read(ios).sub("MARKETING_VERSION = #{version};", "MARKETING_VERSION = 2.4;"))
    reject_change("inconsistent") { Versions.prepare("3.0.0") }
  end
end
puts "Shared release checks passed"
